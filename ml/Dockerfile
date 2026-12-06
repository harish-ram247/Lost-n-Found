FROM python:3.12-slim
WORKDIR /app
RUN useradd --system --no-create-home app
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
# Download the embedding model while building (decision 0026), so the container starts without
# network access and every start uses exactly the same files. A build argument, so another model
# can be built for comparison: docker build --build-arg EMBEDDING_MODEL=<fastembed id> ml
ARG EMBEDDING_MODEL=sentence-transformers/all-MiniLM-L6-v2
ENV EMBEDDING_MODEL=$EMBEDDING_MODEL \
    MODEL_CACHE=/models
RUN python -c "import os; from fastembed import TextEmbedding; TextEmbedding(os.environ['EMBEDDING_MODEL'], cache_dir=os.environ['MODEL_CACHE'])" \
    && chmod -R a+rX /models
COPY app app
USER app
EXPOSE 8000
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
