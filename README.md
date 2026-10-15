# SentinelPay

Session-centric anomaly detection for e-banking activity. This is a B.Tech capstone project. All data in this repository is synthetic, produced by a simulator that is part of the project. The reported numbers say nothing about real fraud rates.

## What it does

A simulator generates bank events for a population of users. The events are published to Kafka, stored in PostgreSQL, grouped into sessions, and turned into features in five categories: authentication, device, behavioural, temporal and transactional. An Isolation Forest trained on normal sessions gives each session a risk score and a risk level. A dashboard lists the alerts and shows, for each one, which category deviated most.

```
simulator -> Kafka (bank-events) -> consumer -> PostgreSQL -> sessionization
                                                                   |
dashboard <- Spring Boot API <- scored sessions <- Python scoring service
```

## Repository layout

- `src/` Spring Boot backend (Java 21): generator, Kafka consumer, sessionization, scoring client, dashboard API and the dashboard page in `src/main/resources/static/index.html`.
- `ml/` Python code: `detect.py` (offline evaluation), `train_model.py` (trains and saves the model), `scoring_service.py` (FastAPI service), and `data/sessions.csv` (exported sessions, seed 42).

## Requirements

- Java 21
- PostgreSQL 16
- Apache Kafka 4.0 in KRaft mode, listening on `localhost:9092`
- Python 3.12 or newer

The Redis dependency is declared in `pom.xml` but is not used yet.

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

3. Set up Python and train the model. Run this from the repository root:

```
cd ml
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
python train_model.py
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
curl "http://localhost:8080/generate?users=200&days=60&seed=42"
curl http://localhost:8080/sessionize
curl http://localhost:8080/score-sessions
```

`/generate` deletes the existing events and users before it creates new ones. Wait a few seconds after it so the consumer can store all events. Then open the dashboard at `http://localhost:8080/`.

## Offline evaluation

```
python ml/detect.py
```

This trains on 140 users and tests on 60 other users, so no user appears on both sides. Results on the test set with seed 42:

| Detector | Alerts | Precision | Recall |
|---|---|---|---|
| Rule baseline | 102 | 1.000 | 0.797 |
| Isolation Forest, HIGH only | 75 | 0.773 | 0.453 |
| Isolation Forest, MEDIUM and HIGH | 151 | 0.470 | 0.555 |

The rule baseline does well here because the simulated attacks are easy to separate. The planned experiments add overlap between normal and attack behaviour to test this.

The dashboard scores every session, including users the model trained on, so its detection rates are slightly higher than the held-out numbers above.

## Status

Working: event generation, Kafka ingestion, sessionization, feature extraction, model training and scoring, dashboard.

Not done yet: streaming sessionization with Redis, category ablation, overlap and cross-session experiments, and an adaptive attacker.
