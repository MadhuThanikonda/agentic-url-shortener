FROM python:3.12-slim
WORKDIR /app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt && useradd -m relay && mkdir /data && chown relay /data
COPY shortener ./shortener
USER relay
ENV RELAY_DB=/data/relay.db
EXPOSE 8000
CMD ["uvicorn","shortener.api:factory","--factory","--host","0.0.0.0","--port","8000"]
