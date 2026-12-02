"""Train the detectors once and save them for the scoring service.

The Isolation Forest uses the same model, split and seed as detect.py, so its MEDIUM and
HIGH thresholds match the evaluation there. One-Class SVM, LOF and the z-score detector are
fitted on the same normal training sessions and used as extra votes in the live service.

Usage (from the repo root):
  python ml/train_model.py
  python ml/train_model.py ml/data/sessions_o50_s42.csv
"""
import os
import sys

import joblib
import numpy as np
from sklearn.ensemble import IsolationForest
from sklearn.model_selection import GroupShuffleSplit

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
from detect import CATEGORIES, FEATURES, SEED, load  # noqa: E402
from detectors import fit_extra  # noqa: E402


def main(path):
    df = load(path)
    split = GroupShuffleSplit(n_splits=1, test_size=0.3, random_state=SEED)
    tr_idx, _ = next(split.split(df, groups=df["user_id"]))
    train = df.iloc[tr_idx]
    normal = train[train["anomalous"] == 0]

    model = IsolationForest(n_estimators=200, random_state=SEED)
    model.fit(normal[FEATURES])
    scores = -model.score_samples(normal[FEATURES])
    t_med, t_high = np.quantile(scores, [0.95, 0.99])

    extra = fit_extra(normal, SEED)

    bundle = {
        "model": model,
        "t_med": float(t_med),
        "t_high": float(t_high),
        "mu": normal[FEATURES].mean(),
        "sd": normal[FEATURES].std().replace(0, 1),
        "features": FEATURES,
        "categories": CATEGORIES,
        "extra": extra,
    }
    out = os.path.join(HERE, "model.joblib")
    joblib.dump(bundle, out)
    print(f"Trained on {len(normal)} normal sessions from {train['user_id'].nunique()} users")
    print(f"Isolation Forest: MEDIUM threshold {t_med:.4f}, HIGH threshold {t_high:.4f}")
    print("Extra detector alert thresholds:", {k: round(v, 4) for k, v in extra["thresholds"].items()})
    print(f"Saved {out}")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else os.path.join(HERE, "data", "sessions.csv"))
