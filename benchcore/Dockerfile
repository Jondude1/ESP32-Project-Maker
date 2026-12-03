FROM python:3.11-slim-bookworm

RUN apt-get -o Acquire::ForceIPv4=true update \
    && DEBIAN_FRONTEND=noninteractive apt-get -o Acquire::ForceIPv4=true install -y --no-install-recommends g++ \
    && rm -rf /var/lib/apt/lists/*

RUN useradd --create-home --uid 10001 benchcore

WORKDIR /app
COPY server/ /app/server/

ENV PYTHONUNBUFFERED=1 \
    BENCHCORE_PORT=8650 \
    BENCHCORE_CACHE=/var/cache/benchcore \
    BENCHCORE_MAX_RUN_SECONDS=600

RUN mkdir -p /var/cache/benchcore \
    && chown -R benchcore:benchcore /var/cache/benchcore /app

USER benchcore

# Pre-compile core and all library objects into the cache and fail fast if anything does not compile.
RUN python3 /app/server/precompile.py

EXPOSE 8650

HEALTHCHECK --interval=30s --timeout=5s --start-period=5s --retries=3 \
    CMD python3 -c "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8650/health', timeout=3)" || exit 1

CMD ["python3", "/app/server/benchcore_server.py"]
