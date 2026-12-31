"""Run: python3 -m unittest discover -s eval (standard library only)."""
import contextlib
import gzip
import io
import json
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import load


class Service:
    """Keeps documents like ask-service does."""

    def __init__(self):
        self.stored, self.answers, self.puts = {}, {}, []
        service = self

        class Handler(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def do_GET(self):
                self.reply(200 if self.path.rsplit("/", 1)[1] in service.stored else 404)

            def do_PUT(self):
                body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
                doc = self.path.rsplit("/", 1)[1]
                service.puts.append(doc)
                planned = service.answers.get(doc)
                status = planned.pop(0) if planned else 200
                if status == 200:
                    service.stored[doc] = body
                self.reply(status)

            def reply(self, status):
                self.send_response(status)
                self.send_header("Content-Length", "2")
                self.end_headers()
                self.wfile.write(b"{}")

            def log_message(self, *args):
                pass

        self.server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.base = f"http://127.0.0.1:{self.server.server_port}"
        threading.Thread(target=self.server.serve_forever, daemon=True).start()


class LoadTest(unittest.TestCase):
    def setUp(self):
        self.service = Service()
        self.addCleanup(self.service.server.server_close)
        self.addCleanup(self.service.server.shutdown)
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.file = Path(folder.name) / "documents.jsonl.gz"
        self.small = Path(folder.name) / "small.json"
        docs = [{"doc_id": f"d{i}", "title": f"Title {i}", "content": f"Text é {i}", "source_type": "slack"} for i in range(40)]
        docs[3]["content"] = "a\0b"
        with gzip.open(self.file, "wt", encoding="utf-8") as f:
            f.writelines(json.dumps(d) + "\n" for d in docs)
        self.small.write_text(json.dumps({"questions": ["q"], "docs": ["d1", "d2"]}))

    def run_load(self, *args):
        self.out = io.StringIO()
        with contextlib.redirect_stdout(self.out), contextlib.redirect_stderr(self.out):
            return load.main([str(self.file), "--base", self.service.base, "--pause", "0", *args])

    def test_should_store_every_document(self):
        self.assertEqual(0, self.run_load())
        self.assertEqual(40, len(self.service.stored))
        self.assertEqual({"title": "Title 7", "text": "Text é 7", "source": "slack"}, self.service.stored["d7"])

    def test_should_replace_characters_the_service_refuses(self):
        self.run_load()
        self.assertEqual("a\ufffdb", self.service.stored["d3"]["text"])

    def test_should_skip_documents_already_stored(self):
        self.run_load()
        self.service.puts.clear()
        self.assertEqual(0, self.run_load())
        self.assertEqual([], self.service.puts)

    def test_should_load_only_the_selection(self):
        self.assertEqual(0, self.run_load("--only", str(self.small)))
        self.assertEqual({"d1", "d2"}, set(self.service.stored))

    def test_should_fail_and_name_the_document_when_one_is_refused(self):
        self.service.answers["d5"] = [400]
        self.assertEqual(1, self.run_load())
        self.assertIn("d5", self.out.getvalue())
        self.assertIn("400", self.out.getvalue())
        self.assertNotIn("Text", self.out.getvalue())

    def test_should_try_again_when_service_is_unavailable(self):
        self.service.answers["d5"] = [503, 503]
        self.assertEqual(0, self.run_load())
        self.assertIn("d5", self.service.stored)

    def test_should_fail_when_service_stays_unavailable(self):
        self.service.answers["d5"] = [503] * 50
        self.assertEqual(1, self.run_load())

    def test_should_fail_when_nothing_listens(self):
        self.assertEqual(1, load.main([str(self.file), "--base", "http://127.0.0.1:1", "--pause", "0"]))

    def test_should_fail_when_selected_document_is_missing(self):
        self.small.write_text(json.dumps({"docs": ["d1", "nowhere"]}))
        self.assertEqual(1, self.run_load("--only", str(self.small)))
        self.assertIn("nowhere", self.out.getvalue())


if __name__ == "__main__":
    unittest.main()
