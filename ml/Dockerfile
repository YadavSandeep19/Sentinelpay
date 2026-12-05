FROM python:3.12-slim

WORKDIR /app

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY scoring_service.py detectors.py detect.py ./

# model.joblib is not part of the image. docker-compose.yml mounts it at /app/model.joblib.
EXPOSE 8000
CMD ["uvicorn", "scoring_service:app", "--host", "0.0.0.0", "--port", "8000"]
