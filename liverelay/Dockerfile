FROM python:3.11-slim-bookworm

RUN useradd --create-home --uid 10002 liverelay

WORKDIR /app
COPY server/ /app/server/

ENV PYTHONUNBUFFERED=1 \
    LIVE_RELAY_PORT=8651

RUN chown -R liverelay:liverelay /app

USER liverelay

EXPOSE 8651

HEALTHCHECK --interval=30s --timeout=5s --start-period=5s --retries=3 \
    CMD python3 -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8651/health', timeout=3)" || exit 1

CMD ["python3", "/app/server/liverelay_server.py"]
