import asyncio
import os
import threading
import time
import unittest
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from sentinelflow import RateLimitResult, SentinelFlow


class FakeServer(ThreadingHTTPServer):
    daemon_threads = True
    status = 200
    delay = 0.0
    close_after_answer = False
    connections = 0


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def setup(self):
        super().setup()
        self.server.connections += 1

    def do_POST(self):
        self.rfile.read(int(self.headers["Content-Length"]))
        time.sleep(self.server.delay)
        self.send_response(self.server.status)
        self.send_header("Content-Length", "0")
        self.end_headers()
        self.close_connection = self.server.close_after_answer

    def log_message(self, *args):
        pass


class ClientTest(unittest.TestCase):
    def setUp(self):
        self.server = FakeServer(("127.0.0.1", 0), Handler)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()
        self.addCleanup(self.server.server_close)
        self.addCleanup(self.server.shutdown)
        self.url = f"http://127.0.0.1:{self.server.server_port}"

    def test_an_outage_is_not_mistaken_for_a_limit(self):
        limiter = SentinelFlow(self.url, timeout=0.2)
        with self.assertLogs("sentinelflow") as logs:
            for status in (401, 403, 500):
                self.server.status = status
                self.assertEqual(RateLimitResult(True, checked=False), limiter.check("a"))
            self.server.delay = 1
            self.assertEqual(RateLimitResult(True, checked=False), limiter.check("a"))
        self.assertEqual(1, len(logs.output))
        self.assertFalse(SentinelFlow("http://127.0.0.1:1", on_failure="block").check("a").allowed)

    def test_reuses_the_connection_and_survives_that_the_server_closes_it(self):
        limiter = SentinelFlow(self.url)
        for _ in range(3):
            self.assertTrue(limiter.check("a").checked)
        self.assertEqual(1, self.server.connections)
        self.server.close_after_answer = True
        for _ in range(3):
            self.assertTrue(limiter.check("a").checked)
            time.sleep(0.05)

    def test_refuses_an_empty_key(self):
        with self.assertRaises(ValueError):
            SentinelFlow(self.url).check(" ")


@unittest.skipUnless(os.environ.get("SENTINELFLOW_URL"), "needs SENTINELFLOW_URL")
class RealServerTest(unittest.TestCase):
    def test_is_refused_over_the_limit(self):
        limiter = SentinelFlow(os.environ["SENTINELFLOW_URL"], os.environ.get("SENTINELFLOW_API_KEY"), timeout=5)
        key = f'python:"ü":{uuid.uuid4()}'
        first = limiter.check(key)
        self.assertTrue(first.checked and first.allowed)
        self.assertEqual(first.limit - 1, first.remaining)
        self.assertTrue(asyncio.run(limiter.check_async(key, first.remaining)).allowed)
        refused = limiter.check(key, first.limit)
        self.assertTrue(refused.checked)
        self.assertFalse(refused.allowed)
        self.assertGreaterEqual(refused.retry_after_seconds, 1)


if __name__ == "__main__":
    unittest.main()
