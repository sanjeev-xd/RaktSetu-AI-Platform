FROM python:3.14-slim
WORKDIR /service
COPY pyproject.toml uv.lock ./
RUN python -m pip install --no-cache-dir uv==0.13.8
RUN uv sync --no-dev --frozen
COPY app ./app
ENV PYTHONUNBUFFERED=1
EXPOSE 8090
CMD ["uv", "run", "--no-sync", "uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8090", "--no-access-log"]
