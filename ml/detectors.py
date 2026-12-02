"""Detectors used by the live scoring service.

The Isolation Forest drives the risk level (LOW, MEDIUM, HIGH). The other detectors are
scored on the same session and reported as votes, so a session can show, for example,
"alerted by Isolation Forest, One-Class SVM and the rules".

Alert thresholds for the extra detectors are the 99th percentile of their scores on held
out normal sessions of other users, the same rule as in experiments.py.
"""
import numpy as np
from sklearn.model_selection import GroupShuffleSplit
from sklearn.neighbors import LocalOutlierFactor
from sklearn.preprocessing import StandardScaler
from sklearn.svm import OneClassSVM

from detect import FEATURES, rule_baseline

VOTE_ORDER = ["iforest", "ocsvm", "lof", "zscore", "rules"]
OCSVM_SAMPLE = 6000
JITTER = 0.01
QUANTILE = 0.99


def _jitter(values, seed):
    """Many sessions have identical feature vectors, which breaks LOF; a tiny jitter avoids exact duplicates."""
    rng = np.random.default_rng(seed)
    return values + rng.normal(0, JITTER, size=values.shape)


def fit_extra(normal, seed):
    """Fits One-Class SVM, LOF and the z-score detector on normal sessions.
    `normal` needs the feature columns and user_id. Returns a dict that can be pickled."""
    inner = GroupShuffleSplit(n_splits=1, test_size=0.2, random_state=seed)
    fit_idx, val_idx = next(inner.split(normal, groups=normal["user_id"]))
    fit, val = normal.iloc[fit_idx], normal.iloc[val_idx]

    mu, sd = fit[FEATURES].mean(), fit[FEATURES].std().replace(0, 1)
    scaler = StandardScaler().fit(fit[FEATURES])

    sample = fit[FEATURES].sample(n=min(OCSVM_SAMPLE, len(fit)), random_state=seed)
    ocsvm = OneClassSVM(nu=0.01, gamma="scale").fit(scaler.transform(sample))
    lof = LocalOutlierFactor(n_neighbors=35, novelty=True).fit(
        _jitter(scaler.transform(fit[FEATURES]), seed))

    parts = {"mu": mu, "sd": sd, "scaler": scaler, "ocsvm": ocsvm, "lof": lof, "seed": seed}
    scores = raw_scores(parts, val)
    parts["thresholds"] = {name: float(np.quantile(s, QUANTILE)) for name, s in scores.items()}
    return parts


def raw_scores(parts, frame):
    """Scores of the extra detectors for the rows of `frame` (higher means more unusual)."""
    X = frame[FEATURES]
    z = ((X - parts["mu"]) / parts["sd"]).abs().max(axis=1).to_numpy()
    scaled = parts["scaler"].transform(X)
    return {
        "zscore": z,
        "ocsvm": -parts["ocsvm"].score_samples(scaled),
        "lof": -parts["lof"].score_samples(_jitter(scaled, parts["seed"])),
    }


def votes(parts, frame, iforest_alert):
    """For every row, the list of detectors that raise an alert.
    `iforest_alert` is a boolean array from the Isolation Forest MEDIUM threshold."""
    scores = raw_scores(parts, frame)
    rules = rule_baseline(frame).to_numpy().astype(bool)
    out = []
    for i in range(len(frame)):
        v = []
        if iforest_alert[i]:
            v.append("iforest")
        for name in ("ocsvm", "lof", "zscore"):
            if scores[name][i] >= parts["thresholds"][name]:
                v.append(name)
        if rules[i]:
            v.append("rules")
        out.append([n for n in VOTE_ORDER if n in v])
    return out, scores
