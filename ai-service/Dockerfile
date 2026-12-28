FROM python:3.14-slim AS build
WORKDIR /service
COPY pyproject.toml uv.lock ./
RUN python -m pip install --no-cache-dir uv==0.13.8 \
    && uv sync --locked --no-dev --no-install-project --no-cache --no-python-downloads

FROM python:3.14-slim
WORKDIR /service
COPY --from=build /service/.venv ./.venv
COPY app ./app
ENV PORT=10000 PYTHONUNBUFFERED=1 PYTHONDONTWRITEBYTECODE=1 \
    OMP_NUM_THREADS=1 OPENBLAS_NUM_THREADS=1 MKL_NUM_THREADS=1
USER 10001:10001
EXPOSE 10000
ENTRYPOINT ["/service/.venv/bin/python", "-m", "app.cloud"]
