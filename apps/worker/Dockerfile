ARG PYTHON_IMAGE=python:3.13-slim
FROM ${PYTHON_IMAGE} AS base
USER root
ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PYTHONPATH=/app/src
WORKDIR /app
COPY apps/worker/pyproject.toml ./
COPY apps/worker/src ./src
RUN --mount=type=cache,target=/root/.cache/pip \
    pip install \
        fastapi==0.116.1 \
        httpx==0.28.1 \
        ortools==9.14.6206 \
        pydantic==2.11.7 \
        pydantic-settings==2.10.1 \
        'uvicorn[standard]==0.35.0'

FROM base AS test-deps
COPY apps/worker/tests ./tests
RUN --mount=type=cache,target=/root/.cache/pip \
    pip install pytest==8.4.1 pytest-asyncio==1.1.0 ruff==0.12.7

FROM test-deps AS test
RUN pytest
RUN ruff check src tests

FROM base AS runtime
RUN getent passwd rdf >/dev/null || useradd --system --uid 10001 rdf
USER rdf
EXPOSE 8090
CMD ["uvicorn", "rdf_worker.main:app", "--host", "0.0.0.0", "--port", "8090"]
