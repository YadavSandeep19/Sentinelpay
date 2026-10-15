"""SentinelPay early prototype: rule baseline + Isolation Forest on session features.

Usage (from the repo root):
  python ml/detect.py
  python ml/detect.py path/to/sessions.csv
"""
import os
import sys
import numpy as np
import pandas as pd
from sklearn.ensemble import IsolationForest
from sklearn.model_selection import GroupShuffleSplit

SEED = 42
HERE = os.path.dirname(os.path.abspath(__file__))
DATA = os.path.join(HERE, "data")
CATEGORIES = {
    "authentication": ["failed_attempts"],
    "device": ["new_device", "new_region"],
    "behavioural": ["beneficiary_added", "action_count"],
    "temporal": ["login_hour_deviation", "hours_since_prev"],
    "transactional": ["transfer_count", "max_transfer_ratio"],
}
FEATURES = [f for fs in CATEGORIES.values() for f in fs]


def load(path):
    df = pd.read_csv(path)
    for c in ["anomalous", "new_device", "new_region", "beneficiary_added"]:
        df[c] = df[c].astype(str).str.lower().isin(["t", "true", "1"]).astype(int)
    # 999 marks the user's first session (no previous one); cap it
    df["hours_since_prev"] = df["hours_since_prev_session"].clip(upper=72)
    return df


def rule_baseline(df):
    return (
        (df["failed_attempts"] >= 3)
        | ((df["beneficiary_added"] == 1) & (df["max_transfer_ratio"] > 3))
        | ((df["new_device"] == 1) & (df["max_transfer_ratio"] > 3))
    ).astype(int)


def metrics(y, pred):
    tp = int(((pred == 1) & (y == 1)).sum())
    fp = int(((pred == 1) & (y == 0)).sum())
    fn = int(((pred == 0) & (y == 1)).sum())
    tn = int(((pred == 0) & (y == 0)).sum())
    prec = tp / (tp + fp) if tp + fp else 0.0
    rec = tp / (tp + fn) if tp + fn else 0.0
    return {
        "alerts": tp + fp, "TP": tp, "FP": fp, "FN": fn,
        "precision": round(prec, 3), "recall": round(rec, 3),
        "FPR (standard)": round(fp / (fp + tn), 4) if fp + tn else 0.0,
        "false alert share": round(fp / (tp + fp), 3) if tp + fp else 0.0,
    }


def main(path):
    df = load(path)
    split = GroupShuffleSplit(n_splits=1, test_size=0.3, random_state=SEED)
    tr_idx, te_idx = next(split.split(df, groups=df["user_id"]))
    train, test = df.iloc[tr_idx].copy(), df.iloc[te_idx].copy()
    normal_train = train[train["anomalous"] == 0]

    print(f"Sessions: {len(df)}  anomalous: {df['anomalous'].sum()}")
    print(f"Train users: {train['user_id'].nunique()}  test users: {test['user_id'].nunique()}  (no overlap)")

    # Isolation Forest trained on normal sessions only
    model = IsolationForest(n_estimators=200, random_state=SEED)
    model.fit(normal_train[FEATURES])
    train_scores = -model.score_samples(normal_train[FEATURES])
    test["score"] = -model.score_samples(test[FEATURES])

    # risk levels from the score distribution of normal training sessions
    t_med, t_high = np.quantile(train_scores, [0.95, 0.99])
    test["risk"] = np.where(test["score"] >= t_high, "HIGH",
                   np.where(test["score"] >= t_med, "MEDIUM", "LOW"))

    # reason: category whose features deviate most from normal training data
    mu, sd = normal_train[FEATURES].mean(), normal_train[FEATURES].std().replace(0, 1)
    z = ((test[FEATURES] - mu) / sd).abs()
    cat_z = pd.DataFrame({c: z[fs].max(axis=1) for c, fs in CATEGORIES.items()})
    test["top_category"] = cat_z.idxmax(axis=1)

    y = test["anomalous"]
    print("\n=== Test set results ===")
    print("Rule baseline      :", metrics(y, rule_baseline(test)))
    print("Isolation Forest   :", metrics(y, (test["risk"] == "HIGH").astype(int)), "(HIGH only)")
    print("Isolation Forest   :", metrics(y, (test["risk"] != "LOW").astype(int)), "(MEDIUM + HIGH)")

    print("\n=== Recall per scenario (IF, MEDIUM + HIGH) ===")
    flagged = test["risk"] != "LOW"
    for sc, g in test[test["anomalous"] == 1].groupby("scenario"):
        print(f"  {sc:32s} {flagged[g.index].mean():.2f}  (n={len(g)})")

    print("\n=== Risk level counts ===")
    print(test["risk"].value_counts().to_string())

    print("\n=== Sample HIGH alerts ===")
    cols = ["id", "user_id", "scenario", "score", "top_category"]
    print(test[test["risk"] == "HIGH"].sort_values("score", ascending=False)[cols].head(10).to_string(index=False))

    out = os.path.join(DATA, "scored_sessions.csv")
    test[cols + ["anomalous", "risk"]].to_csv(out, index=False)
    print("\nSaved", out)
    print("Note: synthetic data, labels come from the generator. Not real fraud rates.")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else os.path.join(DATA, "sessions.csv"))
