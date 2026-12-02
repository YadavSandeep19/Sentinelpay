"""SentinelPay scoring service. Spring sends sessions, gets risk score, level, top category and detector votes back.

Run (after train_model.py has created model.joblib):
  cd ml && uvicorn scoring_service:app --port 8000
"""
import os

import joblib
import numpy as np
import pandas as pd
from fastapi import FastAPI
from pydantic import BaseModel

from detectors import votes

HERE = os.path.dirname(os.path.abspath(__file__))
bundle = joblib.load(os.path.join(HERE, "model.joblib"))
MODEL = bundle["model"]
T_MED, T_HIGH = bundle["t_med"], bundle["t_high"]
MU, SD = bundle["mu"], bundle["sd"]
FEATURES, CATEGORIES = bundle["features"], bundle["categories"]
EXTRA = bundle.get("extra")   # missing if model.joblib was made by an older train_model.py

app = FastAPI(title="SentinelPay scoring service")


class SessionIn(BaseModel):
    id: int
    failed_attempts: float
    new_device: int
    new_region: int
    beneficiary_added: int
    action_count: float
    login_hour_deviation: float
    hours_since_prev_session: float
    transfer_count: float
    max_transfer_ratio: float


@app.get("/health")
def health():
    return {"status": "ok", "t_med": T_MED, "t_high": T_HIGH, "extra_detectors": EXTRA is not None}


@app.post("/score")
def score(sessions: list[SessionIn]):
    if not sessions:
        return []
    df = pd.DataFrame([s.model_dump() for s in sessions])
    # 999 marks the user's first session (no previous one); cap it, same as detect.py
    df["hours_since_prev"] = df["hours_since_prev_session"].clip(upper=72)
    X = df[FEATURES]

    scores = -MODEL.score_samples(X)
    z = ((X - MU) / SD).abs()
    cat_z = pd.DataFrame({c: z[fs].max(axis=1) for c, fs in CATEGORIES.items()})
    top = cat_z.idxmax(axis=1)

    if EXTRA is not None:
        vote_lists, _ = votes(EXTRA, df, np.asarray(scores >= T_MED))
    else:
        vote_lists = [[] for _ in range(len(df))]

    out = []
    for i in range(len(df)):
        sc = float(scores[i])
        risk = "HIGH" if sc >= T_HIGH else "MEDIUM" if sc >= T_MED else "LOW"
        out.append({"id": int(df.loc[i, "id"]), "score": sc, "risk": risk,
                    "top_category": str(top.iloc[i]), "votes": vote_lists[i]})
    return out
