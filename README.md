# SentinelPay

Session-centric anomaly detection for e-banking activity. This is a B.Tech capstone project. All data in this repository is synthetic, produced by a simulator that is part of the project. The reported numbers say nothing about real fraud rates.

## What it does

Bank events come from a simulator or from a small mini-bank web page. They are published to Kafka, stored in PostgreSQL, grouped into sessions, and turned into features in five categories: authentication, device, behavioural, temporal and transactional. An Isolation Forest trained on normal sessions gives each session a risk score and a risk level. One-Class SVM, Local Outlier Factor, a z-score detector and a fixed rule set score the same session and are shown as votes. A dashboard lists the alerts for the whole dataset, and a live monitor shows sessions from the mini-bank as they close.

```
simulator / mini-bank -> Kafka (bank-events) -> consumer -> PostgreSQL -> sessionization
                                                                              |
dashboard, live monitor <- Spring Boot API <- scored sessions <- Python scoring service
```

## Repository layout

- `src/main/java` Spring Boot backend (Java 21): generator, Kafka consumer, sessionization, scoring client, mini-bank API (`BankController`), live monitor API (`LiveController`), CSV export for the experiments.
- `src/main/resources/static` pages: `index.html` (batch dashboard), `bank/index.html` (mini-bank), `monitor.html` (live monitor).
- `src/test` unit tests for sessionization and the live monitor reasons.
- `ml/detect.py` shared feature definitions, rule baseline and a quick evaluation.
- `ml/detectors.py` One-Class SVM, LOF and z-score detectors used as votes by the live service.
- `ml/train_model.py` trains and saves `model.joblib`; `ml/scoring_service.py` is the FastAPI scoring service.
- `ml/experiments.py` detector comparison, category ablation (RQ1) and metric sensitivity (RQ3).
- `ml/rq2.py` robustness to an attacker who spreads activity over several sessions (RQ2).
- `ml/figures.py` builds the paper figures from the result tables.
- `ml/run_batch.sh`, `ml/run_rq2.sh` build the experiment datasets through the running backend.
- `ml/tests` unit tests for the Python side.
- `RESULTS_SECTION.md` the results section of the paper in draft form.

## Requirements

- Java 21
- PostgreSQL 16
- Apache Kafka 4.x in KRaft mode, listening on `localhost:9092`
- Python 3.12 or newer

Redis is not used. An earlier design kept open sessions in Redis, but sessions are now built from the events stored in PostgreSQL.

## Setup

1. Create the database. Run this in `psql` as a superuser:

```sql
CREATE USER sentinel WITH PASSWORD 'sentinel123';
CREATE DATABASE sentinelpay OWNER sentinel;
```

These are local development credentials. They are set in `src/main/resources/application.properties`.

2. Start Kafka and create the topic. Replace `<kafka-dir>` with your Kafka folder:

```
<kafka-dir>/bin/kafka-server-start.sh <kafka-dir>/config/server.properties
<kafka-dir>/bin/kafka-topics.sh --bootstrap-server localhost:9092 --create --topic bank-events --partitions 3 --replication-factor 1
```

3. Set up Python and train the models. Run this from the repository root:

```
cd ml
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
python train_model.py data/sessions_o50_s42.csv
```

4. Start the scoring service from the `ml` folder, and leave it running:

```
uvicorn scoring_service:app --port 8000
```

5. Start the backend from the repository root:

```
./mvnw spring-boot:run
```

## Running the pipeline

With everything running, call these in order:

```
curl "http://localhost:8080/generate?users=200&days=60&seed=42&overlap=0.5&attackRate=0.02"
curl http://localhost:8080/sessionize
curl http://localhost:8080/score-sessions
```

`/generate` deletes the existing events and users before it creates new ones. Wait until the Spring log stops printing "Stored ... events from Kafka" before calling `/sessionize`. Then open the dashboard at `http://localhost:8080/`.

Generator parameters:

| Parameter | Meaning |
|---|---|
| `overlap` | 0 gives clean data; 1 makes normal and attack behaviour overlap strongly |
| `attackRate` | chance per customer and day that an attack or campaign starts |
| `spread` | 0 gives the usual attack mix; k from 1 to 6 splits one takeover over k sessions |
| `cloned` | 1 lets the spread attacker use a known device of the victim, so the device feature gives no signal |

## Live demo

1. Open the mini-bank at `http://localhost:8080/bank/` and the monitor at `http://localhost:8080/monitor.html`.
2. Log in with any customer id printed by `run_batch.sh` or `run_rq2.sh` (the demo password is `demo123`).
3. Use the demo controls to pick a device, a location and the login hour, make a transfer or add a beneficiary, and log out.
4. The session closes on logout and the monitor shows its risk level, the evidence by category and the detectors that alerted.

## Experiments

The experiments run on CSV files exported from the backend. Build the datasets first, then run the scripts from the `ml` folder with the virtual environment active.

```
bash ml/run_batch.sh                                  # 3 overlap levels, seeds 42 to 44 (SEEDS="42 43 44 45 46" for five)
python ml/experiments.py                              # customer-grouped split
python ml/experiments.py --split time                 # time-ordered split
bash ml/run_rq2.sh                                    # spread 1 to 4, five seeds, attacker on a known device
python ml/rq2.py --prefix rq2c
python ml/figures.py
```

Tables are written to `ml/results` and figures to `ml/figures`. The unit tests run with:

```
python -m unittest discover -s ml/tests -v
./mvnw test
```

## Limitations

- The data is synthetic and the labels come from the generator.
- The attack rate in the experiments (about 0.7% of sessions) is far above real fraud rates, so precision values would be much lower in practice.
- The live service uses one trained model; the thresholds come from the dataset it was trained on.
- Redis and a fully streaming sessionization are not part of the system.
