import http.client
import http.server
import io
import json
from pathlib import Path
import threading
import unittest
import urllib.error
from unittest import mock

import senddart
from senddart import http_client
from senddart.exceptions import SendDartError
from .test_http_client import FakeResponse


class RecoveryTests(unittest.TestCase):
    def setUp(self):
        senddart.api_key = "mb_test"
        senddart.base_url = "http://127.0.0.1"
        senddart.max_retries = 2
        self.addCleanup(setattr, senddart, "api_key", None)
        self.addCleanup(setattr, senddart, "base_url", None)
        self.addCleanup(setattr, senddart, "max_retries", None)

    def test_shared_recovery_corpus(self):
        local = (Path(__file__).parent / "fixtures/http-recovery-corpus.json").read_text()
        shared = Path(__file__).parents[2] / "scripts/http-recovery-corpus.json"
        if shared.is_file():
            self.assertEqual(local, shared.read_text(), "Refresh the package corpus from scripts/http-recovery-corpus.json")
        cases = json.loads(local)
        for case in cases:
            with self.subTest(case=case["name"]):
                calls = []
                def respond(req, **kwargs):
                    calls.append(req)
                    if case.get("key"):
                        self.assertEqual(req.get_header("Idempotency-key"), case["key"])
                    if len(calls) == 1:
                        raise urllib.error.HTTPError(req.full_url, case["status"], "failure", {"Retry-After": "0"}, io.BytesIO(json.dumps(case["body"]).encode()))
                    return FakeResponse(b'{"id":"em_retry"}')
                with mock.patch.object(http_client._opener, "open", side_effect=respond), mock.patch("time.sleep"):
                    if case["attempts"] == 1:
                        with self.assertRaises(SendDartError) as caught:
                            http_client.request(case["method"], case["path"], {}, {"idempotency_key": case.get("key")})
                        self.assertEqual(caught.exception.status_code, case["status"])
                    else:
                        http_client.request(case["method"], case["path"], {}, {"idempotency_key": case.get("key")})
                self.assertEqual(len(calls), case["attempts"])

    def test_direct_timeout_and_truncated_reads_keep_sdk_error(self):
        for error in (TimeoutError("read timed out"), http.client.IncompleteRead(b"partial", 20)):
            for raw in (False, True):
                with mock.patch.object(http_client._opener, "open", side_effect=error) as opened:
                    with self.assertRaises(SendDartError) as caught:
                        (http_client.request_raw if raw else http_client.request)("GET", "/domains")
                    self.assertEqual(caught.exception.name, "network_error")
                    self.assertEqual(opened.call_count, 1)

    def test_error_body_read_failure_closes_response(self):
        body = mock.Mock()
        body.read.side_effect = TimeoutError("error response stalled")
        error = urllib.error.HTTPError("http://127.0.0.1", 503, "failure", {}, body)
        with mock.patch.object(http_client._opener, "open", side_effect=error):
            with self.assertRaises(SendDartError): http_client.request("POST", "/emails", {})
        body.close.assert_called_once()

    def test_redirect_never_forwards_credentials(self):
        seen = []
        class Target(http.server.BaseHTTPRequestHandler):
            def do_GET(self):
                seen.append(self.headers.get("Authorization"))
                self.send_response(200); self.end_headers(); self.wfile.write(b"{}")
            def log_message(self, *args): pass
        target = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Target)
        class Origin(Target):
            def do_GET(self):
                self.send_response(302)
                self.send_header("Location", f"http://127.0.0.1:{target.server_port}/target")
                self.end_headers()
        origin = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Origin)
        for server in (target, origin): threading.Thread(target=server.serve_forever, daemon=True).start()
        try:
            senddart.base_url = f"http://127.0.0.1:{origin.server_port}"
            with self.assertRaises(SendDartError) as caught: senddart.Domains.list()
            self.assertEqual(caught.exception.status_code, 302)
            self.assertEqual(seen, [])
        finally:
            for server in (origin, target): server.shutdown(); server.server_close()

    def test_reply_forward_health_and_recovery_metadata(self):
        seen = []
        def respond(req, **kwargs):
            seen.append(req)
            return FakeResponse(b'{"custom_host":null,"status":"shared","checked_at":"2026-09-10T00:00:00Z"}')
        with mock.patch.object(http_client._opener, "open", side_effect=respond):
            senddart.Emails.Receiving.reply("rcv_one", {"text": "a  b\n\n c"}, {"idempotency_key": "reply-1"})
            senddart.Emails.Receiving.forward("rcv_one", {}, {"idempotency_key": "forward-1"})
            self.assertEqual(senddart.Domains.tracking_health("domain one")["status"], "shared")
        self.assertEqual(seen[0].get_header("Idempotency-key"), "reply-1")
        self.assertEqual(seen[1].get_header("Idempotency-key"), "forward-1")
        self.assertTrue(seen[2].full_url.endswith("/domains/domain%20one/tracking-health"))
        self.assertEqual(json.loads(seen[0].data)["text"], "a  b\n\n c")
        error = http_client._error_from(422, b'{"statusCode":503,"id":"em_one","reserved":[{"id":"em_one"}],"unsent_count":0}')
        self.assertEqual((error.status_code, error.id, error.reserved, error.unsent_count), (422, "em_one", [{"id":"em_one"}], 0))


# Inbox reply, forward and draft send honour Idempotency-Key (one send per key
# for 24h), so a generic 503 on them is retried exactly like POST /emails: only
# when a non-blank key was sent.
_INBOX_SENDS = (
    ("reply", "/inboxes/inb_1/threads/thr_1/emails/msg_1/reply",
     lambda options: senddart.Inboxes.Threads.reply("inb_1", "thr_1", "msg_1", {"text": "a  b\n\n c"}, options)),
    ("forward", "/inboxes/inb_1/threads/thr_1/emails/msg_1/forward",
     lambda options: senddart.Inboxes.Threads.forward("inb_1", "thr_1", "msg_1", {"to": ["c@x.com"]}, options)),
    ("draft send", "/inboxes/inb_1/drafts/drf_1/send",
     lambda options: senddart.Inboxes.Drafts.send("inb_1", "drf_1", options)),
)


class InboxSendRetryTests(unittest.TestCase):
    def setUp(self):
        senddart.api_key = "mb_test"
        senddart.base_url = "http://127.0.0.1"
        senddart.max_retries = 2
        self.addCleanup(setattr, senddart, "api_key", None)
        self.addCleanup(setattr, senddart, "base_url", None)
        self.addCleanup(setattr, senddart, "max_retries", None)

    def _outage_then_sent(self, call):
        """First answer is a proxy 503 (Retry-After: 0), later ones the send result."""
        calls = []
        def respond(req, **kwargs):
            calls.append(req)
            if len(calls) == 1:
                raise urllib.error.HTTPError(req.full_url, 503, "failure", {"Retry-After": "0"}, io.BytesIO(b"proxy unavailable"))
            return FakeResponse(b'{"object":"email","id":"em_1","inbox_id":"inb_1","thread_id":"thr_1"}')
        with mock.patch.object(http_client._opener, "open", side_effect=respond), mock.patch("time.sleep"):
            try:
                return call(), calls
            except SendDartError as error:
                return error, calls

    def test_keyed_inbox_sends_retry_once_after_a_503_and_succeed(self):
        for name, path, send in _INBOX_SENDS:
            with self.subTest(send=name):
                out, calls = self._outage_then_sent(lambda: send({"idempotency_key": f"{name}-1"}))
                self.assertEqual(out["id"], "em_1")
                self.assertEqual(len(calls), 2)
                for req in calls:
                    self.assertEqual(req.get_method(), "POST")
                    self.assertEqual(req.full_url, "http://127.0.0.1" + path)
                    self.assertEqual(req.get_header("Idempotency-key"), f"{name}-1")
                    self.assertEqual(req.data, calls[0].data)

    def test_unkeyed_inbox_sends_are_not_retried_after_a_503(self):
        for name, _path, send in _INBOX_SENDS:
            for options in (None, {}, {"idempotency_key": None}, {"idempotency_key": "   "}):
                with self.subTest(send=name, options=options):
                    out, calls = self._outage_then_sent(lambda: send(options))
                    self.assertIsInstance(out, SendDartError)
                    self.assertEqual(out.status_code, 503)
                    self.assertEqual(len(calls), 1)

    def test_inbox_send_paths_treat_trailing_slash_and_query_like_emails(self):
        def attempts(path):
            _out, calls = self._outage_then_sent(
                lambda: http_client.request("POST", path, {}, {"idempotency_key": "operation-1"}))
            return len(calls)
        self.assertEqual(attempts("/emails"), 2)
        for suffix in ("", "/", "?trace=1"):
            expected = attempts("/emails" + suffix)
            for path in ("/inboxes/inb_1/threads/thr_1/emails/msg_1/reply",
                         "/inboxes/inb_1/threads/thr_1/emails/msg_1/forward",
                         "/inboxes/inb_1/drafts/idr_1/send", "/inboxes/inb%2F1/drafts/idr%201/send"):
                with self.subTest(path=path + suffix):
                    self.assertEqual(attempts(path + suffix), expected)
