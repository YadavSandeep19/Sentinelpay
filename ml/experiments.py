"""SentinelPay offline experiments (RQ1 ablation, detector comparison, RQ3 metric sensitivity).

Reads every ml/data/sessions_o<overlap>_s<seed>.csv exported by the Spring backend
(see run_batch.sh), and writes tables to ml/results/.

Usage (from the repo root):
  python ml/experiments.py                        # customer-grouped split, tables written as comparison_*.csv
  python ml/experiments.py --split time           # time-ordered split, tables written as time_comparison_*.csv
  python ml/experiments.py --quick                # only the first dataset, faster check

Design notes
  - grouped split (default): users are split into train and test (30% of users for test, split
    seed = dataset seed), so no customer appears on both sides.
  - time split: sessions before the 70th percentile of start times are used for training and the
    later ones for testing, the way a deployed system would be used. The same customers appear
    on both sides, so the held-out normal sessions for the alert threshold are taken from the
    last 20% of the training period (sessions of the same customers, but later in time).
  - Unsupervised and statistical detectors are fitted on normal training sessions only.
    Their alert threshold is the 99th percentile of scores on held-out normal sessions of
    other training users.
  - The supervised Random Forest is a reference point only, not a proposed method.
  - Labels come from the generator and are synthetic.
"""
import argparse
import glob
import os
import re
import sys

import numpy as np
import pandas as pd
from sklearn.ensemble import IsolationForest, RandomForestClassifier
from sklearn.metrics import average_precision_score, roc_auc_score, roc_curve
from sklearn.model_selection import GroupShuffleSplit
from sklearn.neighbors import LocalOutlierFactor
from sklearn.preprocessing import StandardScaler
from sklearn.svm import OneClassSVM

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from detect import CATEGORIES, FEATURES, load  # noqa: E402

DATA = os.path.join(HERE, "data")
OUT = os.path.join(HERE, "results")

ALERT_BUDGET = 0.01      # share of test sessions that may be alerted (definition 3)
FPR_TARGET = 0.01        # fixed false-positive rate for TPR@FPR (definition 2)
NORMAL_QUANTILE = 0.99   # alert threshold on normal validation sessions
OCSVM_SAMPLE = 6000      # One-Class SVM is fitted on a sample of normal sessions for speed
SCORED = ["rule", "zscore", "iforest", "lof", "ocsvm"]
ABLATION_DETECTORS = ["iforest", "lof"]
ADD_ORDER = ["transactional", "authentication", "device", "behavioural", "temporal"]


# ---------------------------------------------------------------- detectors

def rule_scores(df, feats):
    """Fixed expert rules. The score is the number of rules that fire (0 to 3).
    A rule that needs a removed feature cannot fire."""
    have = lambda *c: all(x in feats for x in c)  # noqa: E731
    s = np.zeros(len(df))
    if have("failed_attempts"):
        s += (df["failed_attempts"] >= 3).to_numpy()
    if have("beneficiary_added", "max_transfer_ratio"):
        s += ((df["beneficiary_added"] == 1) & (df["max_transfer_ratio"] > 3)).to_numpy()
    if have("new_device", "max_transfer_ratio"):
        s += ((df["new_device"] == 1) & (df["max_transfer_ratio"] > 3)).to_numpy()
    return s


def unsupervised_scores(name, fit, others, feats, seed):
    """Fit on normal sessions `fit`, return one score array per frame in `others` (higher = more anomalous)."""
    X = fit[feats]
    if name == "zscore":
        mu, sd = X.mean(), X.std().replace(0, 1)
        return [((o[feats] - mu) / sd).abs().max(axis=1).to_numpy() for o in others]
    if name == "iforest":
        m = IsolationForest(n_estimators=200, random_state=seed).fit(X)
        return [-m.score_samples(o[feats]) for o in others]
    scaler = StandardScaler().fit(X)
    if name == "lof":
        # many sessions have identical feature vectors, which makes LOF densities blow up;
        # a very small jitter on the standardised features avoids exact duplicates
        jit = np.random.default_rng(seed)
        prep = lambda frame: scaler.transform(frame) + jit.normal(0, 0.01, size=(len(frame), len(feats)))  # noqa: E731
        m = LocalOutlierFactor(n_neighbors=35, novelty=True).fit(prep(X))
        return [-m.score_samples(prep(o[feats])) for o in others]
    if name == "ocsvm":
        sample = X.sample(n=min(OCSVM_SAMPLE, len(X)), random_state=seed)
        m = OneClassSVM(nu=0.01, gamma="scale").fit(scaler.transform(sample))
        return [-m.score_samples(scaler.transform(o[feats])) for o in others]
    raise ValueError(name)


def run_detector(name, train, test, feats, seed, mode="grouped"):
    """Returns (test scores, alert threshold)."""
    if name == "rule":
        return rule_scores(test, feats), 1.0
    normal = train[train["anomalous"] == 0]
    if mode == "time":
        # threshold sessions come from the last 20% of the training period, so they are later than the fit sessions
        t = pd.to_datetime(normal["start_time"])
        cut = t.quantile(0.8)
        fit, val = normal[t <= cut], normal[t > cut]
    else:
        inner = GroupShuffleSplit(n_splits=1, test_size=0.2, random_state=seed)
        fit_idx, val_idx = next(inner.split(normal, groups=normal["user_id"]))
        fit, val = normal.iloc[fit_idx], normal.iloc[val_idx]
    test_s, val_s = unsupervised_scores(name, fit, [test, val], feats, seed)
    return test_s, float(np.quantile(val_s, NORMAL_QUANTILE))


def run_forest(train, test, feats, seed):
    rf = RandomForestClassifier(n_estimators=200, class_weight="balanced_subsample",
                                min_samples_leaf=2, random_state=seed, n_jobs=1)
    rf.fit(train[feats], train["anomalous"])
    return rf.predict_proba(test[feats])[:, 1], 0.5


# ---------------------------------------------------------------- metrics

def ranked_order(score, rng):
    """Highest score first; ties are broken at random so a coarse score is not favoured by row order."""
    return np.lexsort((rng.random(len(score)), -score))


def evaluate(y, score, thr, rule_alerts, rule_recall, rng):
    y = np.asarray(y)
    pos, n = int(y.sum()), len(y)
    pred = score >= thr
    tp = int((pred & (y == 1)).sum())
    fp = int((pred & (y == 0)).sum())
    alerts = tp + fp
    precision = tp / alerts if alerts else 0.0
    recall = tp / pos if pos else 0.0
    f1 = 2 * precision * recall / (precision + recall) if precision + recall else 0.0
    neg = n - pos

    fpr, tpr, _ = roc_curve(y, score)
    order = ranked_order(score, rng)
    k = max(1, int(round(ALERT_BUDGET * n)))
    tp_budget = int(y[order[:k]].sum())

    cum_tp = np.cumsum(y[order])
    reduction = np.nan
    if rule_recall is not None and rule_alerts:
        reached = np.where(cum_tp / pos >= rule_recall - 1e-12)[0]
        if len(reached):
            reduction = 1 - (reached[0] + 1) / rule_alerts

    return {
        "alerts": alerts, "TP": tp, "FP": fp,
        "precision": precision, "recall": recall, "f1": f1,
        "pr_auc": average_precision_score(y, score), "roc_auc": roc_auc_score(y, score),
        # the five false-positive definitions (RQ3)
        "fp_def1_fpr": fp / neg if neg else 0.0,
        "fp_def2_tpr_at_fpr": float(np.interp(FPR_TARGET, fpr, tpr)),
        "fp_def3_recall_at_budget": tp_budget / pos if pos else 0.0,
        "fp_def4_alert_reduction": reduction,
        "fp_def5_false_alert_share": fp / alerts if alerts else 0.0,
        "fp_at_budget": k - tp_budget,
    }, order, k


def scenario_recall(test, order, k):
    top = np.zeros(len(test), dtype=bool)
    top[order[:k]] = True
    out = {}
    att = test[test["anomalous"] == 1]
    for sc, g in att.groupby("scenario"):
        out["recall_" + sc] = float(top[g.index].mean())
    return out


# ---------------------------------------------------------------- experiments

def variants():
    """(label, feature list) for the RQ1 ablation."""
    out = [("full", FEATURES)]
    for cat in CATEGORIES:
        out.append(("minus_" + cat, [f for c, fs in CATEGORIES.items() if c != cat for f in fs]))
    acc = []
    for cat in ADD_ORDER:
        acc = acc + CATEGORIES[cat]
        out.append(("only_" + "+".join(ADD_ORDER[:ADD_ORDER.index(cat) + 1]), list(acc)))
    return out


def make_split(df, mode, seed):
    """Returns train and test frames. mode is 'grouped' or 'time'."""
    if mode == "time":
        t = pd.to_datetime(df["start_time"])
        cut = t.quantile(0.7)
        return df[t <= cut].reset_index(drop=True), df[t > cut].reset_index(drop=True)
    split = GroupShuffleSplit(n_splits=1, test_size=0.3, random_state=seed)
    tr, te = next(split.split(df, groups=df["user_id"]))
    return df.iloc[tr].reset_index(drop=True), df.iloc[te].reset_index(drop=True)


def run_dataset(path, rows_main, rows_rq1, mode="grouped"):
    m = re.search(r"sessions_o(\d+)_s(\d+)\.csv$", path)
    overlap, seed = int(m.group(1)) / 100.0, int(m.group(2))
    df = load(path)
    train, test = make_split(df, mode, seed)
    y = test["anomalous"].to_numpy()
    rng = np.random.default_rng(seed)
    tag = f"overlap={overlap:.2f} seed={seed} split={mode}"
    print(f"[{tag}] sessions={len(df)} anomalous={int(df['anomalous'].sum())} "
          f"test sessions={len(test)} test attacks={int(y.sum())}", flush=True)

    # --- detector comparison, all features
    results, rule_alerts, rule_recall = {}, None, None
    for name in SCORED + ["forest"]:
        score, thr = (run_forest(train, test, FEATURES, seed) if name == "forest"
                      else run_detector(name, train, test, FEATURES, seed, mode))
        if name == "rule":
            pred = score >= thr
            rule_alerts = int(pred.sum())
            rule_recall = float((pred & (y == 1)).sum() / y.sum())
        res, order, k = evaluate(y, score, thr, rule_alerts, rule_recall, rng)
        res.update(scenario_recall(test, order, k))
        rows_main.append({"overlap": overlap, "seed": seed, "detector": name, **res})
        results[name] = res
        print(f"   {name:8s} alerts={res['alerts']:5d} precision={res['precision']:.3f} "
              f"recall={res['recall']:.3f} pr_auc={res['pr_auc']:.3f}", flush=True)

    # --- RQ1 ablation
    for det in ABLATION_DETECTORS:
        for label, feats in variants():
            score, thr = run_detector(det, train, test, feats, seed, mode)
            res, order, k = evaluate(y, score, thr, None, None, rng)
            res.update(scenario_recall(test, order, k))
            rows_rq1.append({"overlap": overlap, "seed": seed, "detector": det, "variant": label, **res})
        print(f"   ablation done for {det}", flush=True)


def mean_std(df, by, cols):
    g = df.groupby(by)[cols]
    mean, std = g.mean(), g.std(ddof=0)
    out = mean.round(3).astype(str) + " +- " + std.round(3).astype(str)
    out["n_seeds"] = df.groupby(by)["seed"].nunique()
    return out


def rq3_rankings(main):
    defs = {  # column, higher is better
        "fp_def1_fpr": False, "fp_def2_tpr_at_fpr": True, "fp_def3_recall_at_budget": True,
        "fp_def4_alert_reduction": True, "fp_def5_false_alert_share": False,
    }
    sub = main[main["detector"].isin(SCORED)]
    mean = sub.groupby(["overlap", "detector"])[list(defs)].mean()
    rows = []
    for ov in sorted(sub["overlap"].unique()):
        block = mean.loc[ov]
        ranks = pd.DataFrame({c: block[c].rank(ascending=not hi, method="min") for c, hi in defs.items()})
        for det in block.index:
            rows.append({"overlap": ov, "detector": det, **{c: int(ranks.loc[det, c]) for c in defs},
                         **{c + "_value": round(float(block.loc[det, c]), 4) for c in defs}})
    return pd.DataFrame(rows)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--quick", action="store_true", help="use only the first dataset")
    ap.add_argument("--split", choices=["grouped", "time"], default="grouped",
                    help="grouped = unseen customers in the test set, time = later sessions in the test set")
    args = ap.parse_args()
    pre = "time_" if args.split == "time" else ""

    files = sorted(glob.glob(os.path.join(DATA, "sessions_o*_s*.csv")))
    if not files:
        sys.exit("No sessions_o*_s*.csv files in ml/data. Run ml/run_batch.sh first.")
    if args.quick:
        files = files[:1]
    os.makedirs(OUT, exist_ok=True)

    rows_main, rows_rq1 = [], []
    for f in files:
        run_dataset(f, rows_main, rows_rq1, args.split)

    main_df, rq1_df = pd.DataFrame(rows_main), pd.DataFrame(rows_rq1)
    main_df.to_csv(os.path.join(OUT, pre + "comparison_all.csv"), index=False)
    rq1_df.to_csv(os.path.join(OUT, pre + "rq1_all.csv"), index=False)

    cols = ["precision", "recall", "f1", "pr_auc", "roc_auc", "fp_def5_false_alert_share"]
    comp = mean_std(main_df, ["overlap", "detector"], cols)
    comp.to_csv(os.path.join(OUT, pre + "comparison_summary.csv"))

    rq1_cols = ["pr_auc", "recall", "fp_def3_recall_at_budget", "fp_at_budget", "fp_def1_fpr"]
    rq1 = mean_std(rq1_df, ["overlap", "detector", "variant"], rq1_cols)
    rq1.to_csv(os.path.join(OUT, pre + "rq1_summary.csv"))

    scen_cols = [c for c in rq1_df.columns if c.startswith("recall_")]
    rq1_df.groupby(["overlap", "detector", "variant"])[scen_cols].mean().round(3).to_csv(
        os.path.join(OUT, pre + "rq1_per_scenario.csv"))

    ranks = rq3_rankings(main_df)
    ranks.to_csv(os.path.join(OUT, pre + "rq3_rankings.csv"), index=False)

    pd.set_option("display.width", 220)
    pd.set_option("display.max_columns", 30)
    print("\n=== Detector comparison (mean +- std over seeds) ===")
    print(comp.to_string())
    print("\n=== RQ1 ablation, Isolation Forest ===")
    print(rq1.xs("iforest", level="detector").to_string())
    print("\n=== RQ3 detector ranks under the five false-positive definitions (1 = best) ===")
    print(ranks[["overlap", "detector"] + [c for c in ranks.columns if c.startswith("fp_def") and not c.endswith("_value")]].to_string(index=False))
    print(f"\nTables written to {OUT}")
    print("Note: synthetic data, labels come from the generator. Not real fraud rates.")


if __name__ == "__main__":
    main()
