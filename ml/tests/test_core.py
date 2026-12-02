"""Unit tests for the Python side. Run from the repo root:  python -m unittest discover -s ml/tests -v"""
import os
import sys
import unittest

import numpy as np
import pandas as pd

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))

from detect import FEATURES, load, rule_baseline  # noqa: E402
from detectors import fit_extra, votes  # noqa: E402
from rq2 import add_window_features, evaluate  # noqa: E402


def sessions(rows):
    """Builds a frame in the shape produced by load()."""
    base = dict(id=0, user_id=1, start_time="2026-01-01 10:00:00", anomalous=0, scenario="NORMAL",
                failed_attempts=0, new_device=0, new_region=0, beneficiary_added=0, action_count=3,
                login_hour_deviation=0, hours_since_prev_session=24.0, transfer_count=0,
                max_transfer_ratio=0.0, campaign_id="")
    df = pd.DataFrame([{**base, "id": i, **r} for i, r in enumerate(rows)])
    df["hours_since_prev"] = df["hours_since_prev_session"].clip(upper=72)
    return df


class RuleBaselineTest(unittest.TestCase):
    def test_three_failed_logins_fire(self):
        df = sessions([{"failed_attempts": 3}, {"failed_attempts": 2}])
        self.assertEqual(rule_baseline(df).tolist(), [1, 0])

    def test_new_beneficiary_with_large_transfer_fires(self):
        df = sessions([{"beneficiary_added": 1, "max_transfer_ratio": 4.0},
                       {"beneficiary_added": 1, "max_transfer_ratio": 2.0}])
        self.assertEqual(rule_baseline(df).tolist(), [1, 0])

    def test_new_device_with_large_transfer_fires(self):
        df = sessions([{"new_device": 1, "max_transfer_ratio": 3.5}, {"new_device": 1, "max_transfer_ratio": 0.5}])
        self.assertEqual(rule_baseline(df).tolist(), [1, 0])


class LoadTest(unittest.TestCase):
    def test_booleans_and_first_session_cap(self):
        path = os.path.join(HERE, "_tmp_sessions.csv")
        pd.DataFrame([{"id": 1, "user_id": 1, "start_time": "2026-01-01 10:00:00", "anomalous": "true",
                       "scenario": "X", "failed_attempts": 0, "new_device": "false", "new_region": "true",
                       "beneficiary_added": "false", "action_count": 3, "login_hour_deviation": 0,
                       "hours_since_prev_session": 999.0, "transfer_count": 0, "max_transfer_ratio": 0.0}]
                     ).to_csv(path, index=False)
        try:
            df = load(path)
        finally:
            os.remove(path)
        self.assertEqual(int(df.loc[0, "anomalous"]), 1)
        self.assertEqual(int(df.loc[0, "new_region"]), 1)
        self.assertEqual(float(df.loc[0, "hours_since_prev"]), 72.0)


class WindowFeatureTest(unittest.TestCase):
    def frame(self):
        return sessions([
            {"start_time": "2026-01-01 10:00:00", "failed_attempts": 1},
            {"start_time": "2026-01-02 10:00:00", "failed_attempts": 2},
            {"start_time": "2026-01-05 10:00:00", "failed_attempts": 4},
            {"start_time": "2026-01-02 10:00:00", "failed_attempts": 7, "user_id": 2},
        ])

    def test_window_sums_only_sessions_inside_the_window(self):
        out = add_window_features(self.frame(), 48).sort_values(["user_id", "start_time"]).reset_index(drop=True)
        # user 1: day 1 sees itself, day 2 sees day 1 and day 2, day 5 sees only itself (3 days after day 2)
        self.assertEqual(out.loc[:2, "w_failed"].tolist(), [1.0, 3.0, 4.0])
        self.assertEqual(out.loc[:2, "w_sessions"].tolist(), [1.0, 2.0, 1.0])

    def test_window_never_looks_at_the_future(self):
        out = add_window_features(self.frame(), 1000)
        first = out[(out.user_id == 1) & (out.start_time == "2026-01-01 10:00:00")].iloc[0]
        self.assertEqual(first["w_failed"], 1.0)

    def test_users_do_not_mix(self):
        out = add_window_features(self.frame(), 1000)
        u2 = out[out.user_id == 2].iloc[0]
        self.assertEqual(u2["w_failed"], 7.0)
        self.assertEqual(u2["w_sessions"], 1.0)


class EvaluateTest(unittest.TestCase):
    def test_campaign_recall_counts_a_campaign_once_when_any_session_is_in_the_budget(self):
        n = 200
        rows = [{} for _ in range(n)]
        rows[0] = {"anomalous": 1, "campaign_id": "c1"}
        rows[1] = {"anomalous": 1, "campaign_id": "c1"}
        rows[2] = {"anomalous": 1, "campaign_id": "c2"}
        rows[3] = {"anomalous": 1, "campaign_id": "c2"}
        test = sessions(rows)
        score = np.zeros(n)
        score[0] = 1.0   # alert budget is 1% of 200 = 2 alerts
        score[2] = 0.9
        res = evaluate(test, score, np.random.default_rng(0))
        self.assertEqual(res["campaign_recall"], 1.0)   # one session of each campaign is alerted
        self.assertEqual(res["session_recall"], 0.5)    # but only two of four attack sessions are
        self.assertEqual(res["fp_at_budget"], 0)


class ExtraDetectorTest(unittest.TestCase):
    def test_attack_sessions_collect_more_votes_than_normal_ones(self):
        rng = np.random.default_rng(0)
        n = 1500
        normal = sessions([{"user_id": i % 100, "failed_attempts": int(rng.random() < 0.05),
                            "transfer_count": int(rng.random() < 0.4),
                            "max_transfer_ratio": float(rng.random()) if rng.random() < 0.4 else 0.0,
                            "login_hour_deviation": int(rng.integers(0, 2))} for i in range(n)])
        parts = fit_extra(normal, 42)
        attack = sessions([{"failed_attempts": 6, "new_device": 1, "new_region": 1, "beneficiary_added": 1,
                            "transfer_count": 2, "max_transfer_ratio": 9.0, "login_hour_deviation": 8,
                            "action_count": 6}] * 20)
        v_attack, _ = votes(parts, attack, np.ones(20, dtype=bool))
        v_normal, _ = votes(parts, normal.iloc[:200], np.zeros(200, dtype=bool))
        self.assertGreater(np.mean([len(v) for v in v_attack]), np.mean([len(v) for v in v_normal]) + 2)
        self.assertTrue(all("rules" in v for v in v_attack))
        for v in v_attack + v_normal:
            self.assertTrue(set(v) <= {"iforest", "ocsvm", "lof", "zscore", "rules"})


if __name__ == "__main__":
    unittest.main()
