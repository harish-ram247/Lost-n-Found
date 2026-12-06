"""Measures the ML service image for each model: size, start-up, memory and speed.

    docker build -t lostnfound-ml:minilm ml
    docker build -t lostnfound-ml:jina --build-arg EMBEDDING_MODEL=jinaai/jina-embeddings-v2-small-en ml
    python -m eval.bench_service minilm=lostnfound-ml:minilm jina=lostnfound-ml:jina
    python -m eval.bench_service --one-core minilm=lostnfound-ml:minilm jina=lostnfound-ml:jina

--one-core pins the container to one CPU and sets EMBEDDING_THREADS=1, like a 1-vCPU host.
(Limiting CPU time with --cpus instead leaves the container seeing every host core: ONNX Runtime
then starts one thread per core, they take turns on the one allowed, and every request is several
times slower. That measures the mistake, not the model.)

The texts are the matching set's reports, written the way the backend sends them. Needs Docker.
"""

from __future__ import annotations

import argparse
import json
import statistics
import subprocess
import time
import urllib.request

from eval import dataset
from eval.embed import text_of

PORT = 8077
URL = f"http://127.0.0.1:{PORT}"


def _sh(*args: str) -> str:
    return subprocess.run(args, check=True, capture_output=True, text=True).stdout.strip()


def _post(texts: list[str]) -> dict:
    req = urllib.request.Request(f"{URL}/embed", json.dumps({"texts": texts}).encode(), {"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=120) as r:
        return json.loads(r.read())


def _mib(container: str, file: str) -> float:
    return int(_sh("docker", "exec", container, "cat", f"/sys/fs/cgroup/{file}")) / 2**20


def bench(image: str, texts: list[str], one_core: bool) -> dict:
    run = ["docker", "run", "-d", "--rm", "-p", f"127.0.0.1:{PORT}:8000"]
    if one_core:
        run += ["--cpuset-cpus", "0", "-e", "EMBEDDING_THREADS=1"]
    start = time.perf_counter()
    container = _sh(*run, image)
    try:
        while True:  # the model loads before the server answers
            try:
                urllib.request.urlopen(f"{URL}/health", timeout=1).read()
                break
            except OSError:
                if time.perf_counter() - start > 120:
                    raise TimeoutError(f"{image} didn't start")
                time.sleep(0.1)
        startup = time.perf_counter() - start
        dims = _post(texts[:1])["dimensions"]
        for _ in range(3):  # warm-up
            _post(texts[:32])
        one = []
        for t in texts[:60]:
            t0 = time.perf_counter()
            _post([t])
            one.append(1000 * (time.perf_counter() - t0))
        batch = []
        for i in range(20):
            t0 = time.perf_counter()
            _post([texts[(i * 32 + j) % len(texts)] for j in range(32)])
            batch.append(1000 * (time.perf_counter() - t0))
        peak = _mib(container, "memory.peak")
    finally:
        subprocess.run(["docker", "stop", "-t", "2", container], capture_output=True)
        time.sleep(1)
    disk = _sh("docker", "image", "ls", image, "--format", "{{.Size}}")
    return {"dims": dims, "disk": disk, "startup": startup, "peak": peak,
            "one": statistics.median(one), "batch": statistics.median(batch), "batch_max": max(batch)}


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("images", nargs="+", metavar="NAME=IMAGE")
    parser.add_argument("--one-core", action="store_true", help="one CPU and one thread, like a small host")
    args = parser.parse_args(argv)

    s = dataset.load()
    texts = [text_of(r) for r in [*s.lost, *s.found]]
    print(f"{len(texts)} texts, {statistics.mean(map(len, texts)):.0f} characters on average; "
          f"{'one core, one thread' if args.one_core else 'every core Docker has'}.\n")
    print("| Model | Image on disk | Dims | Start-up s | Peak memory MiB | 1 text ms | 32 texts ms (median) | 32 texts ms (max) |")
    print("| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |")
    for name, image in (pair.split("=", 1) for pair in args.images):
        r = bench(image, texts, args.one_core)
        print(f"| {name} | {r['disk']} | {r['dims']} | {r['startup']:.1f} | {r['peak']:.0f} | {r['one']:.1f} | "
              f"{r['batch']:.0f} | {r['batch_max']:.0f} |", flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
