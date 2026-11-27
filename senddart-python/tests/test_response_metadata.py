"""Response headers (last_response / SendDartError.headers), the 409
waiting_enrollments extras, and the auto_paginate generator."""

import io
import json
import threading
import unittest
import urllib.error
from email.message import Message
from unittest import mock

import senddart
from senddart import http_client
from senddart.exceptions import SendDartError

from .helpers import RecordingTestCase


class HeaderResponse:
    """A urllib response with a status and real (case-insensitive) headers."""

    def __init__(self, body, status=200, headers=None):
        self._body = body
        self.status = status
        self.headers = Message()
        for name, value in (headers or {}).items():
            self.headers[name] = value

    def read(self):
        return self._body

    def __enter__(self):
        return self

    def __exit__(self, *args):
        return False


RATE_HEADERS = {"RateLimit-Limit": "10", "RateLimit-Remaining": "7", "RateLimit-Reset": "1"}


class TestLastResponse(unittest.TestCase):
    def setUp(self):
        senddart.api_key = "mb_test_key"
        senddart.base_url = http_client.DEFAULT_BASE_URL
        self.addCleanup(setattr, senddart, "api_key", None)

    def _open(self, *responses):
        return mock.patch("senddart.http_client._opener.open", side_effect=list(responses))

    def test_success_exposes_status_headers_and_rate_limit(self):
        res = HeaderResponse(b'{"id": "cmp_2"}', 201, dict(RATE_HEADERS, **{"X-Request-Id": "req_1"}))
        with self._open(res):
            result = senddart.Campaigns.duplicate("cmp_1")
        self.assertEqual(result, {"id": "cmp_2"})  # the return value is unchanged
        info = senddart.last_response()
        self.assertEqual(info.status_code, 201)
        self.assertEqual(info.headers["ratelimit-remaining"], "7")
        self.assertEqual(info.header("X-REQUEST-ID"), "req_1")
        self.assertIsNone(info.header("missing"))
        self.assertEqual(info.rate_limit, senddart.RateLimit(10, 7, 1, None))

    def test_binary_download_records_headers_too(self):
        res = HeaderResponse(b"type,name", 200, {"Content-Type": "text/csv", **RATE_HEADERS})
        with self._open(res):
            senddart.Domains.records_csv("dom_1")
        self.assertEqual(senddart.last_response().header("content-type"), "text/csv")

    def test_error_carries_headers_and_rate_limit(self):
        senddart.max_retries = 0
        self.addCleanup(setattr, senddart, "max_retries", None)
        body = json.dumps({"statusCode": 429, "name": "rate_limit_exceeded", "message": "slow"}).encode()
        headers = {"RateLimit-Limit": "10", "RateLimit-Remaining": "0",
                   "RateLimit-Reset": "4", "Retry-After": "4"}
        err = urllib.error.HTTPError("https://x/api/emails", 429, "Too Many", headers, io.BytesIO(body))
        with self._open(err):
            with self.assertRaises(SendDartError) as ctx:
                senddart.Emails.list()
        e = ctx.exception
        self.assertEqual(e.headers["retry-after"], "4")
        self.assertEqual(e.rate_limit, senddart.RateLimit(10, 0, 4, 4.0))
        self.assertEqual(senddart.last_response().status_code, 429)
        self.assertEqual(senddart.last_response().rate_limit.remaining, 0)

    def test_network_error_clears_last_response(self):
        with self._open(HeaderResponse(b"{}", 200, RATE_HEADERS)):
            senddart.Account.get()
        self.assertIsNotNone(senddart.last_response())
        with self._open(urllib.error.URLError("refused")):
            with self.assertRaises(SendDartError) as ctx:
                senddart.Account.get()
        self.assertIsNone(senddart.last_response())
        self.assertEqual(ctx.exception.headers, {})
        self.assertEqual(ctx.exception.rate_limit, senddart.RateLimit(None, None, None, None))

    def test_unreadable_rate_limit_headers_read_as_none(self):
        res = HeaderResponse(b"{}", 200, {"RateLimit-Limit": "lots", "RateLimit-Remaining": "-1"})
        with self._open(res):
            senddart.Account.get()
        self.assertEqual(senddart.last_response().rate_limit, senddart.RateLimit(None, None, None, None))

    def test_last_response_is_per_thread(self):
        with self._open(HeaderResponse(b"{}", 200, RATE_HEADERS)):
            senddart.Account.get()
        seen = []
        worker = threading.Thread(target=lambda: seen.append(senddart.last_response()))
        worker.start()
        worker.join()
        self.assertEqual(seen, [None])
        self.assertEqual(senddart.last_response().status_code, 200)

    def test_waiting_enrollments_extras_and_no_retry(self):
        senddart.max_retries = 2
        self.addCleanup(setattr, senddart, "max_retries", None)
        body = json.dumps({
            "statusCode": 409, "name": "waiting_enrollments",
            "message": "12 contacts have been waiting.", "waiting": 12,
            "oldest": "2026-11-20T08:00:00.000Z",
        }).encode()
        calls = []

        def respond(req, **kwargs):
            calls.append(req)
            raise urllib.error.HTTPError(req.full_url, 409, "Conflict", {}, io.BytesIO(body))

        with mock.patch("senddart.http_client._opener.open", side_effect=respond):
            with self.assertRaises(SendDartError) as ctx:
                senddart.Automations.update("auto_1", {"status": "enabled"})
        e = ctx.exception
        self.assertEqual(len(calls), 1)
        self.assertEqual((e.status_code, e.name), (409, "waiting_enrollments"))
        self.assertEqual(e.waiting, 12)
        self.assertEqual(e.oldest, "2026-11-20T08:00:00.000Z")
        self.assertEqual(json.loads(calls[0].data), {"status": "enabled"})

    def test_waiting_extras_absent_on_other_errors(self):
        e = http_client._error_from(422, b'{"name":"validation_error","waiting":"many","oldest":5}')
        self.assertIsNone(e.waiting)
        self.assertIsNone(e.oldest)


class TestAutoPaginate(RecordingTestCase):
    def _pages(self, *pages):
        responses = iter(pages)

        def fake(method, path, body=None, options=None):
            self.calls.append({"method": method, "path": path, "body": body, "options": options})
            return next(responses)

        http_client.request.side_effect = fake

    def test_walks_every_page_with_the_last_id_as_cursor(self):
        self._pages(
            {"object": "list", "has_more": True, "data": [{"id": "cmp_1"}, {"id": "cmp_2"}]},
            {"object": "list", "has_more": False, "data": [{"id": "cmp_3"}]},
        )
        items = list(senddart.auto_paginate(senddart.Campaigns.list))
        self.assertEqual([c["id"] for c in items], ["cmp_1", "cmp_2", "cmp_3"])
        self.assertEqual(
            [c["path"] for c in self.calls],
            ["/campaigns?limit=100", "/campaigns?limit=100&after=cmp_2"],
        )

    def test_passes_filters_and_own_limit_and_start_cursor(self):
        self._pages({"object": "list", "has_more": False, "data": [{"id": "seg_9"}]})
        params = {"domain": "acme.com", "limit": 10, "after": "seg_1"}
        self.assertEqual(len(list(senddart.auto_paginate(senddart.Segments.list, params))), 1)
        self.assertCall("GET", "/segments?domain=acme.com&limit=10&after=seg_1")
        self.assertEqual(params, {"domain": "acme.com", "limit": 10, "after": "seg_1"})

    def test_wraps_lists_that_take_an_id(self):
        self._pages({"object": "list", "has_more": False, "data": []})
        list(senddart.auto_paginate(lambda p: senddart.Automations.runs("auto_1", p), {"status": "failed"}))
        self.assertCall("GET", "/automations/auto_1/runs?limit=100&status=failed")

    def test_is_lazy_and_stops_when_the_caller_stops(self):
        self._pages(
            {"object": "list", "has_more": True, "data": [{"id": "em_1"}, {"id": "em_2"}]},
            {"object": "list", "has_more": True, "data": [{"id": "em_3"}]},
        )
        pages = senddart.auto_paginate(senddart.Emails.list, {"engagement": "opened"})
        self.assertEqual(self.calls, [])
        self.assertEqual(next(pages)["id"], "em_1")
        self.assertEqual(len(self.calls), 1)

    def test_walks_polls_whose_rows_are_keyed_by_email_id(self):
        self._pages(
            {"object": "list", "has_more": True, "data": [{"email_id": "em_1"}, {"email_id": "em_2"}]},
            {"object": "list", "has_more": False, "data": [{"email_id": "em_3"}]},
        )
        items = list(senddart.auto_paginate(senddart.Polls.list))
        self.assertEqual([p["email_id"] for p in items], ["em_1", "em_2", "em_3"])
        self.assertEqual(
            [c["path"] for c in self.calls],
            ["/polls?limit=100", "/polls?limit=100&after=em_2"],
        )

    def test_raises_when_has_more_but_no_cursor_can_be_derived(self):
        """Stopping silently would pass a partial list off as the whole one."""
        for data in ([{"name": "no id"}], [], [{"id": "", "email_id": None}], [{"id": True}]):
            with self.subTest(data=data):
                self.calls.clear()
                self._pages({"object": "list", "has_more": True, "data": data})
                seen = []
                with self.assertRaises(SendDartError) as ctx:
                    for row in senddart.auto_paginate(senddart.Polls.list):
                        seen.append(row)
                self.assertEqual((ctx.exception.status_code, ctx.exception.name), (0, "pagination_error"))
                self.assertEqual(seen, data, "the rows that did arrive are yielded first")
                self.assertEqual(len(self.calls), 1)

    def test_has_more_false_needs_no_cursor(self):
        self._pages({"object": "list", "has_more": False, "data": [{"name": "only"}]})
        self.assertEqual(len(list(senddart.auto_paginate(senddart.Polls.list))), 1)

    def test_a_repeated_cursor_stops_instead_of_looping(self):
        self._pages({"object": "list", "has_more": True, "data": [{"id": "cmp_1"}]})
        self.assertEqual(len(list(senddart.auto_paginate(senddart.Campaigns.list, {"after": "cmp_1"}))), 1)
        self.assertEqual(len(self.calls), 1)

    def test_before_is_rejected(self):
        with self.assertRaises(ValueError):
            senddart.auto_paginate(senddart.Campaigns.list, {"before": "cmp_9"})
        self.assertEqual(self.calls, [])

    def test_errors_propagate_from_the_failing_page(self):
        http_client.request.side_effect = SendDartError(429, "rate_limit_exceeded", "slow")
        with self.assertRaises(SendDartError):
            list(senddart.auto_paginate(senddart.Templates.list))


if __name__ == "__main__":
    unittest.main()
