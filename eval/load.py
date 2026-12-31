"""Load the document slice into a running stack, through the edge.

python3 eval/load.py data/slice/documents.jsonl.gz [--only data/slice/small.json] [--base http://localhost:8082]

Stop it at any time and start it again: documents that are already stored are skipped. Standard library only.
"""
import argparse
import gzip
import json
import sys
import time
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor

TRIES = 5  # for a service that is busy or still starting


def documents(path, only):
    with gzip.open(path, "rt", encoding="utf-8") as lines:
        for line in lines:
            doc = json.loads(line)
            if only is None or doc["doc_id"] in only:
                yield doc


def call(method, url, body=None):
    """The HTTP status, or 0 when there is no answer."""
    data = None if body is None else json.dumps(body, ensure_ascii=False).encode()
    request = urllib.request.Request(url, data, {"Content-Type": "application/json"}, method=method)
    try:
        with urllib.request.urlopen(request, timeout=70) as response:
            return response.status
    except urllib.error.HTTPError as error:
        with error:
            return error.code
    except OSError:
        return 0


def store(base, doc, pause):
    """None when the document is stored, else the reason."""
    url = f"{base}/api/documents/{doc['doc_id']}"
    if call("GET", url) == 200:
        return None
    # Postgres cannot store a NUL character; one document of the slice has some
    body = {"title": doc["title"], "text": doc["content"].replace("\0", "\ufffd"), "source": doc["source_type"]}
    for attempt in range(TRIES):
        status = call("PUT", url, body)
        if status == 200:
            return None
        if status not in (0, 502, 503, 504):
            break
        if attempt < TRIES - 1:
            time.sleep(pause * (attempt + 1))
    return f"{doc['doc_id']}: " + (f"status {status}" if status else "no answer")


def main(argv):
    parser = argparse.ArgumentParser(description="Load the document slice through the edge.")
    parser.add_argument("file")
    parser.add_argument("--only", help="small.json: load only the documents it lists")
    parser.add_argument("--base", default="http://localhost:8082")
    parser.add_argument("--workers", type=int, default=4)
    parser.add_argument("--pause", type=float, default=2, help="seconds, grows with each new try")
    args = parser.parse_args(argv)

    only = None
    if args.only:
        with open(args.only, encoding="utf-8") as f:
            only = set(json.load(f)["docs"])
    docs = list(documents(args.file, only))
    if only and len(docs) != len(only):
        print("not in the file:", *sorted(only - {d["doc_id"] for d in docs}), file=sys.stderr)
        return 1

    with ThreadPoolExecutor(args.workers) as pool:
        for done, problem in enumerate(pool.map(lambda d: store(args.base, d, args.pause), docs), 1):
            if problem:
                pool.shutdown(cancel_futures=True)
                print(f"stopped after {done - 1} of {len(docs)}: {problem}", file=sys.stderr)
                return 1
            if done % 500 == 0:
                print(f"{done} of {len(docs)}", flush=True)
    print(f"{len(docs)} documents stored")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
