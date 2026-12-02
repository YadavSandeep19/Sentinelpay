"""SentinelPay RQ2: robustness to an adaptive attacker who spreads one takeover over k sessions.

Reads ml/data/<prefix>_k<k>_s<seed>.csv (exported by ml/run_rq2.sh) and writes tables to ml/results/.

Usage (from the repo root):
  python ml/rq2.py --prefix rq2c
  python ml/rq2.py --prefix rq2c --quick        # only the first seed of every k

Design notes
  - Every dataset contains normal sessions and adaptive campaigns of k sessions each.
    The attack rate is divided by k, so the number of attack sessions stays about the same.
  - Single-session detection uses the same features as RQ1. Windowed detection adds causal
    features computed over the user's sessions in the last W hours (the current session included).
  - Detectors are fitted on normal training sessions only, users never appear on both sides of the split.
  - Alert budget: 1% of the test sessions. A campaign counts as detected if at least one of its
    sessions is inside the budget.
  - Recovery share = (R_W(k) - R_0(k)) / (R_0(1) - R_0(k)), the part of the recall lost at k sessions
    that a window of W hours gets back. It is only reported when the loss is above 0.05.
"""
import argparse
import glob
import os
import re
import sys

import numpy as np
import pandas as pd
from sklearn.metrics import average_precision_score
from sklearn.model_selection import GroupShuffleSplit

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from detect import FEATURES, load  # noqa: E402
from experiments import ALERT_BUDGET, ranked_order, rule_scores, run_detector  # noqa: E402

DATA = os.path.join(HERE, "data")
OUT = os.path.join(HERE, "results")

WINDOWS = [0, 48, 96, 168]          # hours; 0 means single-session correlation
DETECTORS = ["rule", "iforest", "ocsvm"]
WIN_FEATURES = ["w_failed", "w_new_device", "w_new_region", "w_beneficiary", "w_transfers",
                "w_ratio_sum", "w_sessions"]


def add_window_features(df, hours):
    """Causal window features per user: sessions that started in (t - hours, t], current session included."""
    df = df.sort_values(["user_id", "start_time"]).reset_index(drop=True)
    t = ((pd.to_datetime(df["start_time"]) - pd.Timestamp("2026-01-01")) / pd.Timedelta(hours=1)).to_numpy(float)   # hours
    cols = {
        "w_failed": df["failed_attempts"].to_numpy(float),
        "w_new_device": df["new_device"].to_numpy(float),
        "w_new_region": df["new_region"].to_numpy(float),
        "w_beneficiary": df["beneficiary_added"].to_numpy(float),
        "w_transfers": df["transfer_count"].to_numpy(float),
        "w_ratio_sum": df["max_transfer_ratio"].to_numpy(float),
        "w_sessions": np.ones(len(df)),
    }
    out = {c: np.zeros(len(df)) for c in cols}
    for _, idx in df.groupby("user_id").indices.items():
        tt = t[idx]
        left = np.searchsorted(tt, tt - hours, side="right")     # first session inside the window
        for c, v in cols.items():
            cs = np.concatenate([[0.0], np.cumsum(v[idx])])
            out[c][idx] = cs[np.arange(len(idx)) + 1] - cs[left]
    for c in cols:
        df[c] = out[c]
    return df


def windowed_rule(df):
    """Single-session rules plus the same rules applied to window totals."""
    s = rule_scores(df, FEATURES)
    s = s + (df["w_failed"] >= 3).to_numpy()
    s = s + ((df["w_beneficiary"] >= 1) & (df["w_ratio_sum"] > 3)).to_numpy()
    s = s + ((df["w_new_device"] >= 1) & (df["w_ratio_sum"] > 3)).to_numpy()
    return s


def evaluate(test, score, rng):
    y = test["anomalous"].to_numpy()
    n, pos = len(y), int(y.sum())
    order = ranked_order(score, rng)
    k = max(1, int(round(ALERT_BUDGET * n)))
    top = np.zeros(n, dtype=bool)
    top[order[:k]] = True
    tp = int((top & (y == 1)).sum())
    camp = test.loc[y == 1, "campaign_id"]
    hit = pd.Series(top[y == 1], index=camp.index).groupby(camp).any()
    return {
        "pr_auc": average_precision_score(y, score),
        "session_recall": tp / pos if pos else np.nan,
        "campaign_recall": float(hit.mean()) if len(hit) else np.nan,
        "fp_at_budget": k - tp,
        "test_attack_sessions": pos,
        "test_campaigns": int(camp.nunique()),
    }


def run_dataset(path, rows):
    m = re.search(r"_k(\d+)_s(\d+)\.csv$", path)
    spread, seed = int(m.group(1)), int(m.group(2))
    base = load(path)
    base["campaign_id"] = base["campaign_id"].fillna("")
    print(f"[k={spread} seed={seed}] sessions={len(base)} attack sessions={int(base['anomalous'].sum())}", flush=True)

    for w in WINDOWS:
        df = add_window_features(base, w) if w else base.copy()
        if not w:
            for c in WIN_FEATURES:
                df[c] = 0.0
        split = GroupShuffleSplit(n_splits=1, test_size=0.3, random_state=seed)
        tr, te = next(split.split(df, groups=df["user_id"]))
        train, test = df.iloc[tr].reset_index(drop=True), df.iloc[te].reset_index(drop=True)
        feats = FEATURES + (WIN_FEATURES if w else [])
        rng = np.random.default_rng(seed)
        for det in DETECTORS:
            if det == "rule":
                score = windowed_rule(test) if w else rule_scores(test, FEATURES)
            else:
                score, _ = run_detector(det, train, test, feats, seed)
            res = evaluate(test, score, rng)
            rows.append({"spread": spread, "seed": seed, "window_h": w, "detector": det, **res})
            print(f"   W={w:3d}h {det:8s} campaign_recall={res['campaign_recall']:.3f} "
                  f"session_recall={res['session_recall']:.3f} pr_auc={res['pr_auc']:.3f} "
                  f"fp={res['fp_at_budget']}", flush=True)


def recovery_table(summary):
    """summary: mean metrics per (spread, window_h, detector)."""
    rows = []
    for det in summary.index.get_level_values("detector").unique():
        for metric in ["campaign_recall", "session_recall"]:
            s = summary.xs(det, level="detector")[metric]
            r1 = s.loc[(1, 0)] if (1, 0) in s.index else np.nan
            for (k, w), val in s.items():
                if w == 0 or k == 1:
                    continue
                rk = s.loc[(k, 0)]
                loss = r1 - rk
                share = (val - rk) / loss if loss > 0.05 else np.nan
                rows.append({"detector": det, "metric": metric, "spread": k, "window_h": w,
                             "recall_k1_single": round(r1, 3), "recall_single": round(rk, 3),
                             "recall_window": round(val, 3), "loss": round(loss, 3),
                             "recovery_share": round(share, 3) if not np.isnan(share) else np.nan})
    return pd.DataFrame(rows)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--prefix", default="rq2", help="rq2 = attacker with a new device, rq2c = attacker on a cloned known device")
    ap.add_argument("--quick", action="store_true", help="only the first seed of every spread level")
    args = ap.parse_args()

    files = sorted(glob.glob(os.path.join(DATA, args.prefix + "_k*_s*.csv")))
    if not files:
        sys.exit(f"No {args.prefix}_k*_s*.csv files in ml/data. Run ml/run_rq2.sh first.")
    if args.quick:
        first = {}
        for f in files:
            first.setdefault(re.search(r"_k(\d+)_s", f).group(1), f)
        files = sorted(first.values())
    os.makedirs(OUT, exist_ok=True)

    rows = []
    for f in files:
        run_dataset(f, rows)
    allr = pd.DataFrame(rows)
    allr.to_csv(os.path.join(OUT, f"{args.prefix}_all.csv"), index=False)

    metrics = ["campaign_recall", "session_recall", "pr_auc", "fp_at_budget"]
    g = allr.groupby(["spread", "window_h", "detector"])
    mean, std = g[metrics].mean(), g[metrics].std(ddof=0)
    summary = mean.round(3).astype(str) + " +- " + std.round(3).astype(str)
    summary["n_seeds"] = g["seed"].nunique()
    summary.to_csv(os.path.join(OUT, f"{args.prefix}_summary.csv"))

    rec = recovery_table(mean)
    rec.to_csv(os.path.join(OUT, f"{args.prefix}_recovery.csv"), index=False)

    # extra false positives that a window adds, compared with single-session correlation
    fp = mean["fp_at_budget"].unstack("window_h")
    for w in WINDOWS[1:]:
        fp[f"extra_fp_{w}h"] = fp[w] - fp[0]
    fp.round(2).to_csv(os.path.join(OUT, f"{args.prefix}_extra_fp.csv"))

    pd.set_option("display.width", 220)
    pd.set_option("display.max_columns", 30)
    print("\n=== RQ2: session recall at the 1% alert budget (mean over seeds) ===")
    print(mean["session_recall"].unstack("window_h").round(3).to_string())
    print("\n=== RQ2: campaign recall at the 1% alert budget (mean over seeds) ===")
    print(mean["campaign_recall"].unstack("window_h").round(3).to_string())
    print("\n=== RQ2: PR-AUC (mean over seeds) ===")
    print(mean["pr_auc"].unstack("window_h").round(3).to_string())
    print("\n=== RQ2: test campaigns per seed (mean) ===")
    print(allr.groupby("spread")["test_campaigns"].mean().round(1).to_string())
    print("\n=== RQ2: recovery share of the session recall lost by spreading ===")
    print(rec[rec["metric"] == "session_recall"].to_string(index=False))
    print("\n=== RQ2: false positives inside the budget, and the extra ones a window adds ===")
    print(fp.round(2).to_string())
    print(f"\nTables written to {OUT}")
    print("Note: synthetic data, labels come from the generator.")


if __name__ == "__main__":
    main()
