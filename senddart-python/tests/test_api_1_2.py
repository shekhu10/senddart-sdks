"""1.2.0: per-route timeout floors, the narrowed 429 retry rule and the
Retry-After cap, manual campaign batches (``recipient_limit``), idempotent
campaign and follow-up creation, refused path ids and ``mode`` on campaign
follow-ups. (The ``email_id`` cursor of auto_paginate is tested with the rest
of auto_paginate in test_response_metadata.)"""

import inspect
import io
import json
import unittest
import urllib.error
from unittest import mock

import senddart
from senddart import http_client
from senddart.exceptions import SendDartError

from .helpers import RecordingTestCase
from .test_http_client import FakeResponse


class _WireTestCase(unittest.TestCase):
    """Drives the real HTTP layer with urllib's opener mocked out."""

    def setUp(self):
        senddart.api_key = "mb_test_key"
        senddart.base_url = http_client.DEFAULT_BASE_URL
        self.addCleanup(setattr, senddart, "api_key", None)
        self.addCleanup(setattr, senddart, "base_url", http_client.DEFAULT_BASE_URL)
        self.addCleanup(setattr, senddart, "timeout", None)
        self.addCleanup(setattr, senddart, "max_retries", None)

    def wire(self, call, answers):
        """Run ``call`` against ``answers`` (one per attempt; the last repeats).
        An answer is ``(status, body_dict_or_bytes, headers)``. Returns
        ``(result_or_error, requests, open_kwargs, sleeps)``."""
        requests, kwargs_seen = [], []

        def respond(req, **kwargs):
            requests.append(req)
            kwargs_seen.append(kwargs)
            status, body, headers = answers[min(len(requests), len(answers)) - 1]
            raw = body if isinstance(body, bytes) else json.dumps(body).encode("utf-8")
            if status < 400:
                return FakeResponse(raw)
            raise urllib.error.HTTPError(req.full_url, status, "failure", headers, io.BytesIO(raw))

        with mock.patch.object(http_client._opener, "open", side_effect=respond), \
                mock.patch("time.sleep") as sleep:
            try:
                outcome = call()
            except SendDartError as err:
                outcome = err
        return outcome, requests, kwargs_seen, [c.args[0] for c in sleep.call_args_list]


OK = (200, {"id": "ok"}, {})


# ---- SD1: per-route timeout floors ----

class TestTimeoutFloors(_WireTestCase):
    FLOORS = (
        ("/emails/batch", 120.0),
        ("/contacts/batch", 120.0),
        ("/audiences/aud_1/contacts/batch", 120.0),
        ("/audiences/aud_1/contacts/import", 300.0),
        ("/audiences/aud_1/contacts/import/preview", 300.0),
        ("/audiences/aud_1/contacts/import-sheet", 120.0),
        ("/automations/auto_1/ai", 120.0),
        ("/segments/seg_1/move", 300.0),
    )

    def test_long_routes_use_max_of_timeout_and_floor(self):
        for path, floor in self.FLOORS:
            with self.subTest(path=path):
                self.assertEqual(http_client.timeout_for("POST", path, 30.0), floor)
                # The query string is not part of the route.
                self.assertEqual(http_client.timeout_for("POST", f"{path}?on_conflict=skip", 30.0), floor)
                # A configured timeout above the floor is kept; 0 stays disabled.
                self.assertEqual(http_client.timeout_for("POST", path, 600.0), 600.0)
                self.assertEqual(http_client.timeout_for("POST", path, 0.0), 0.0)
                # The floor belongs to the POST, not to a read sharing the path.
                self.assertEqual(http_client.timeout_for("GET", path, 30.0), 30.0)

    def test_every_other_route_keeps_the_configured_timeout(self):
        for path in ("/emails", "/domains", "/campaigns/c_1/send", "/audiences/aud_1/contacts",
                     "/audiences/aud_1/contacts/import/upload", "/segments/seg_1",
                     "/automations/auto_1", "/emails/batch/extra"):
            with self.subTest(path=path):
                self.assertEqual(http_client.timeout_for("POST", path, 30.0), 30.0)
                self.assertEqual(http_client.timeout_for("POST", path, 5.0), 5.0)

    def test_the_resource_methods_reach_the_socket_with_the_floor(self):
        senddart.timeout = 15
        email = {"from": "a@x.com", "to": "b@y.com", "subject": "s", "text": "t"}
        calls = (
            (lambda: senddart.Batch.send([email]), 120.0),
            (lambda: senddart.Emails.batch([email]), 120.0),
            (lambda: senddart.Contacts.batch({"domain": "acme.com", "contacts": [{"email": "a@x.com"}]}), 120.0),
            (lambda: senddart.Contacts.batch({"audience_id": "aud_1", "contacts": [], "on_conflict": "skip"}), 120.0),
            (lambda: senddart.Contacts.import_csv({"audience_id": "aud_1", "csv": "email\na@x.com"}), 300.0),
            (lambda: senddart.Contacts.preview_import({"audience_id": "aud_1", "storage_key": "k"}), 300.0),
            (lambda: senddart.Audiences.import_sheet("aud_1", {"url": "https://docs.google.com/x"}), 120.0),
            (lambda: senddart.Automations.create_with_ai("auto_1", {"prompt": "welcome"}), 120.0),
            (lambda: senddart.Segments.move("seg_1", {"destination_id": "seg_2", "all": True}), 300.0),
            (lambda: senddart.Domains.list(), 15.0),
            (lambda: senddart.Emails.send(email), 15.0),
        )
        for call, expected in calls:
            _, _, kwargs, _ = self.wire(call, [OK])
            self.assertEqual(kwargs[0]["timeout"], expected)

    def test_a_disabled_timeout_stays_disabled_on_long_routes(self):
        senddart.timeout = 0
        _, _, kwargs, _ = self.wire(lambda: senddart.Segments.move("seg_1", {"destination_id": "seg_2", "all": True}), [OK])
        self.assertIsNone(kwargs[0]["timeout"])


# ---- SD4: which 429s are retried, and the Retry-After cap ----

class TestRetryRules(_WireTestCase):
    def setUp(self):
        super().setUp()
        senddart.max_retries = 2

    def test_permanent_quota_429s_are_raised_at_once(self):
        for name in ("daily_quota_exceeded", "monthly_quota_exceeded", "contact_limit_reached",
                     "automation_quota_exceeded", "ai_credits_exceeded", "max_active_keys"):
            with self.subTest(name=name):
                err, requests, _, sleeps = self.wire(
                    lambda: senddart.Emails.get("em_1"),
                    [(429, {"statusCode": 429, "name": name, "message": "over"}, {"Retry-After": "0"}), OK],
                )
                self.assertIsInstance(err, SendDartError)
                self.assertEqual((err.status_code, err.name), (429, name))
                self.assertEqual(len(requests), 1)
                self.assertEqual(sleeps, [])

    def test_a_429_without_a_recognised_name_is_not_retried(self):
        for body in ({"statusCode": 429, "message": "no name"},
                     {"statusCode": 429, "name": "some_new_limit", "message": "?"},
                     b"Too Many Requests", b""):
            with self.subTest(body=body):
                err, requests, _, _ = self.wire(
                    lambda: senddart.Emails.get("em_1"), [(429, body, {"Retry-After": "0"}), OK]
                )
                self.assertEqual(err.status_code, 429)
                self.assertEqual(len(requests), 1)

    def test_rate_limit_exceeded_is_retried(self):
        result, requests, _, sleeps = self.wire(
            lambda: senddart.Emails.send({"from": "a@x.com", "to": "b@y.com", "subject": "s", "text": "t"}),
            [(429, {"statusCode": 429, "name": "rate_limit_exceeded", "message": "slow"}, {"Retry-After": "2"}), OK],
        )
        self.assertEqual(result, {"id": "ok"})
        self.assertEqual(len(requests), 2)
        self.assertEqual(sleeps, [2.0])

    def test_reputation_limit_is_retried_only_when_marked_retryable(self):
        def warming(reputation):
            body = {"statusCode": 429, "name": "reputation_limit_exceeded", "message": "warm-up"}
            if reputation is not None:
                body["reputation"] = reputation
            return (429, body, {"Retry-After": "0"})

        send = lambda: senddart.Emails.send({"from": "a@x.com", "to": "b@y.com", "subject": "s", "text": "t"})  # noqa: E731
        result, requests, _, _ = self.wire(send, [warming({"retryable": True, "scope": "domain"}), OK])
        self.assertEqual(result, {"id": "ok"})
        self.assertEqual(len(requests), 2)

        for reputation in ({"retryable": False, "scope": "tenant"}, {"scope": "domain"}, None, "true",
                           {"retryable": "true"}, {"retryable": 1}):
            with self.subTest(reputation=reputation):
                err, requests, _, _ = self.wire(send, [warming(reputation), OK])
                self.assertEqual(err.name, "reputation_limit_exceeded")
                self.assertEqual(len(requests), 1)

    def test_a_retry_after_beyond_the_cap_is_raised_with_retry_after_not_slept(self):
        err, requests, _, sleeps = self.wire(
            lambda: senddart.Emails.get("em_1"),
            [(429, {"statusCode": 429, "name": "rate_limit_exceeded", "message": "slow"}, {"Retry-After": "31"}), OK],
        )
        self.assertEqual(err.name, "rate_limit_exceeded")
        self.assertEqual(err.retry_after, 31.0)
        self.assertEqual(err.rate_limit.retry_after, 31)
        self.assertEqual(len(requests), 1)
        self.assertEqual(sleeps, [])

        err, requests, _, sleeps = self.wire(
            lambda: senddart.Domains.list(), [(503, b"proxy unavailable", {"Retry-After": "120"}), OK]
        )
        self.assertEqual((err.status_code, err.retry_after), (503, 120.0))
        self.assertEqual((len(requests), sleeps), (1, []))

    def test_a_retry_after_of_exactly_the_cap_is_still_waited_out(self):
        result, requests, _, sleeps = self.wire(
            lambda: senddart.Emails.get("em_1"),
            [(429, {"statusCode": 429, "name": "rate_limit_exceeded", "message": "slow"}, {"Retry-After": "30"}), OK],
        )
        self.assertEqual(result, {"id": "ok"})
        self.assertEqual((len(requests), sleeps), (2, [30.0]))

    def test_without_retry_after_the_backoff_never_exceeds_the_cap(self):
        senddart.max_retries = 8
        err, requests, _, sleeps = self.wire(
            lambda: senddart.Domains.list(), [(503, b"proxy unavailable", {})]
        )
        self.assertEqual(err.status_code, 503)
        self.assertEqual(len(requests), 9)
        self.assertEqual(sleeps, [0.5, 1.0, 2.0, 4.0, 8.0, 16.0, 30.0, 30.0])


# ---- SD5 and the campaign idempotency keys ----

class TestCampaignSendAndKeys(RecordingTestCase):
    def test_send_forwards_recipient_limit(self):
        self.response = {"id": "c1", "batch_id": "cb_1", "selected_count": 500, "status": "queued",
                         "scheduled_at": None, "recipients": 500}
        params = {"recipient_limit": 500, "scheduled_at": "in 1 hour", "schedule_timezone": "Asia/Kolkata"}
        result = senddart.Campaigns.send("c1", params)
        self.assertCall("POST", "/campaigns/c1/send", params)
        self.assertEqual((result["batch_id"], result["selected_count"]), ("cb_1", 500))
        self.assertIn("recipient_limit", senddart.Campaigns.SendParams.__annotations__)

    def test_create_and_create_followup_forward_an_optional_key(self):
        campaign = {"domain": "acme.com", "from": "Acme <hi@acme.com>", "subject": "Launch",
                    "html": "<p>hi</p>", "send": True}
        senddart.Campaigns.create(campaign, {"idempotency_key": "launch-2026-12"})
        self.assertCall("POST", "/campaigns", campaign, {"idempotency_key": "launch-2026-12"})
        followup = {"condition": "opened", "delay_days": 2, "delay_hours": 0, "html": "<p>again</p>"}
        senddart.Campaigns.create_followup("c1", followup, {"idempotency_key": "c1-followup-1"})
        self.assertCall("POST", "/campaigns/c1/followups", followup, {"idempotency_key": "c1-followup-1"})

        # Never invented: the old call shapes send no options, as before.
        senddart.Campaigns.create(campaign)
        self.assertCall("POST", "/campaigns", campaign, None)
        senddart.Campaigns.create_followup("c1", followup)
        self.assertCall("POST", "/campaigns/c1/followups", followup, None)


class TestCampaignKeysOnTheWire(_WireTestCase):
    def test_the_key_reaches_the_idempotency_key_header(self):
        _, requests, _, _ = self.wire(
            lambda: senddart.Campaigns.create({"domain": "acme.com"}, {"idempotency_key": "launch-1"}), [OK]
        )
        self.assertEqual(requests[0].get_header("Idempotency-key"), "launch-1")
        _, requests, _, _ = self.wire(
            lambda: senddart.Campaigns.create_followup("c1", {"condition": "opened"}, {"idempotency_key": "fu-1"}), [OK]
        )
        self.assertEqual(requests[0].get_header("Idempotency-key"), "fu-1")
        _, requests, _, _ = self.wire(lambda: senddart.Campaigns.create({"domain": "acme.com"}), [OK])
        self.assertIsNone(requests[0].get_header("Idempotency-key"))


class TestSendContinueAndEventKeys(RecordingTestCase):
    def test_send_continue_and_event_send_forward_an_optional_key(self):
        senddart.Campaigns.send("c1", {"recipient_limit": 500}, {"idempotency_key": "c1-batch-3"})
        self.assertCall("POST", "/campaigns/c1/send", {"recipient_limit": 500}, {"idempotency_key": "c1-batch-3"})
        senddart.Campaigns.send("c1", options={"idempotency_key": "c1-send"})
        self.assertCall("POST", "/campaigns/c1/send", {}, {"idempotency_key": "c1-send"})
        senddart.Campaigns.continue_sending("c1", {"idempotency_key": "c1-continue-1"})
        self.assertCall("POST", "/campaigns/c1/continue", None, {"idempotency_key": "c1-continue-1"})
        event = {"event": "signup.completed", "domain": "acme.com", "email": "a@acme.com"}
        senddart.Events.send(event, {"idempotency_key": "evt-1"})
        self.assertCall("POST", "/events/send", event, {"idempotency_key": "evt-1"})

        # Never invented: the old call shapes send no options, as before.
        senddart.Campaigns.send("c1")
        self.assertCall("POST", "/campaigns/c1/send", {}, None)
        senddart.Campaigns.continue_sending("c1")
        self.assertCall("POST", "/campaigns/c1/continue", None, None)


class TestSendContinueAndEventKeysOnTheWire(_WireTestCase):
    def setUp(self):
        super().setUp()
        senddart.max_retries = 2

    def test_the_key_reaches_the_header_and_makes_a_503_retryable(self):
        outage = (503, b"proxy unavailable", {"Retry-After": "0"})
        event = {"event": "signup.completed", "domain": "acme.com", "email": "a@acme.com"}
        calls = (
            ("send", lambda o: senddart.Campaigns.send("c1", {}, o)),
            ("continue", lambda o: senddart.Campaigns.continue_sending("c1", o)),
            ("event send", lambda o: senddart.Events.send(event, o)),
        )
        for name, call in calls:
            with self.subTest(call=name):
                result, requests, _, _ = self.wire(lambda: call({"idempotency_key": "k1"}), [outage, OK])
                self.assertEqual(result, {"id": "ok"})
                self.assertEqual([r.get_header("Idempotency-key") for r in requests], ["k1", "k1"])
                err, requests, _, _ = self.wire(lambda: call(None), [outage, OK])
                self.assertEqual(err.status_code, 503)
                self.assertEqual(len(requests), 1)
                self.assertIsNone(requests[0].get_header("Idempotency-key"))

    def test_only_the_api_path_itself_counts_as_a_keyed_send(self):
        outage = (503, b"proxy unavailable", {"Retry-After": "0"})
        for path, attempts in (("/campaigns", 2), ("/campaigns/c1/test", 2), ("/events/send", 2),
                               ("/events", 1), ("/automations/a1/events/send", 1),
                               ("/audiences/a1/campaigns", 1), ("/campaigns/c1/send?x=1", 1),
                               ("/campaigns/c1/cancel", 1)):
            with self.subTest(path=path):
                _, requests, _, _ = self.wire(
                    lambda: http_client.request("POST", path, {}, {"idempotency_key": "k1"}), [outage, OK]
                )
                self.assertEqual(len(requests), attempts)


# ---- SD12: ids that cannot be a path segment ----

class TestRefusedPathIds(_WireTestCase):
    def test_empty_dot_and_dotdot_are_refused_before_any_request(self):
        for bad in ("", ".", ".."):
            calls = (
                lambda: senddart.Domains.get(bad),
                lambda: senddart.Domains.remove(bad),
                lambda: senddart.Domains.records_csv(bad),
                lambda: senddart.Emails.Receiving.get_raw(bad),
                lambda: senddart.Emails.Receiving.get_attachment("rcv_1", bad),
                lambda: senddart.Contacts.get({"id": bad}),
                lambda: senddart.Contacts.remove({"audience_id": "aud_1", "id": bad}),
                lambda: senddart.Contacts.update({"id": bad, "first_name": "Ada"}),
                lambda: senddart.Audiences.import_sheet(bad, {"url": "https://docs.google.com/x"}),
                lambda: senddart.Polls.get(bad),
                lambda: senddart.Campaigns.remove_followup("c1", bad),
                lambda: senddart.ApiKeys.remove(bad),
                lambda: senddart.Inboxes.remove(bad),
                lambda: senddart.Inboxes.Labels.remove("inb_1", bad),
                lambda: senddart.Suppressions.remove(bad),
            )
            for call in calls:
                with self.subTest(bad=bad, call=call):
                    err, requests, _, _ = self.wire(call, [OK])
                    self.assertIsInstance(err, SendDartError)
                    self.assertEqual((err.status_code, err.name), (0, "validation_error"))
                    self.assertEqual(requests, [], "nothing may be sent")

    def test_ids_that_only_contain_dots_or_slashes_are_sent_encoded(self):
        urls = []
        for ident in ("...", "a.b", "../api-keys", ".hidden"):
            _, requests, _, _ = self.wire(lambda: senddart.Domains.get(ident), [OK])
            urls.append(requests[0].full_url)
        self.assertEqual(urls, [
            "https://www.senddart.com/api/domains/...",
            "https://www.senddart.com/api/domains/a.b",
            "https://www.senddart.com/api/domains/..%2Fapi-keys",
            "https://www.senddart.com/api/domains/.hidden",
        ])


# ---- Webhook test / replay failures are API errors ----

class TestWebhookDeliveryFailures(_WireTestCase):
    def setUp(self):
        super().setUp()
        senddart.max_retries = 2

    def test_a_failed_test_delivery_raises_webhook_delivery_failed(self):
        body = {"statusCode": 422, "name": "webhook_delivery_failed",
                "message": "Your endpoint answered HTTP 500. The test event was not delivered.",
                "object": "webhook_test", "id": "7", "ok": False, "status": 500,
                "error": "HTTP 500", "delivered": False}
        err, requests, _, _ = self.wire(lambda: senddart.Webhooks.test("7"), [(422, body, {}), OK])
        self.assertIsInstance(err, SendDartError)
        self.assertEqual((err.status_code, err.name), (422, "webhook_delivery_failed"))
        self.assertEqual(err.body, body)
        self.assertEqual(len(requests), 1)
        self.assertEqual(requests[0].full_url, "https://www.senddart.com/api/webhooks/7/test")

        disabled = {"statusCode": 422, "name": "validation_error",
                    "message": "This endpoint is disabled. Enable it, then send a test."}
        err, _, _, _ = self.wire(lambda: senddart.Webhooks.test("7"), [(422, disabled, {})])
        self.assertEqual((err.status_code, err.name), (422, "validation_error"))

        result, _, _, _ = self.wire(
            lambda: senddart.Webhooks.test("7"),
            [(200, {"object": "webhook_test", "id": "7", "ok": True, "status": 200, "delivered": True}, {})],
        )
        self.assertTrue(result["delivered"])

    def test_a_failed_replay_raises_webhook_delivery_failed_with_attempt_and_event(self):
        body = {"statusCode": 422, "name": "webhook_delivery_failed", "message": "The replay was not delivered.",
                "object": "webhook_event_replay", "id": "msg_1", "delivered": False,
                "attempt": {"id": "91", "status": "failed", "response_status": 503},
                "event": {"id": "msg_1", "payload": {"type": "email.bounced", "created_at": "t", "data": {}}}}
        err, requests, _, _ = self.wire(lambda: senddart.Webhooks.replay_event("7", "msg_1"), [(422, body, {}), OK])
        self.assertEqual(err.name, "webhook_delivery_failed")
        self.assertFalse(err.body["delivered"])
        self.assertEqual(err.body["attempt"]["status"], "failed")
        self.assertEqual(len(requests), 1)

    def test_the_docs_describe_the_error_and_the_payload_envelope(self):
        self.assertIn("webhook_delivery_failed", inspect.getdoc(senddart.Webhooks.test))
        self.assertIn("webhook_delivery_failed", inspect.getdoc(senddart.Webhooks.replay_event))
        self.assertRegex(inspect.getdoc(senddart.Webhooks.get_event), r'"type", "created_at", "data"')


# ---- Inbox import, inbox send extras, batch item errors ----

class TestInboxImportAndSendExtras(RecordingTestCase):
    def test_import_mail_posts_to_the_import_route(self):
        self.response = {"object": "inbox_import", "inbox_id": "12", "imported": 250, "more": True}
        result = senddart.Inboxes.import_mail("12")
        self.assertCall("POST", "/inboxes/12/import")
        self.assertEqual((result["imported"], result["more"]), (250, True))

    def test_docs_cover_the_new_answer_fields_and_the_key_requirement(self):
        self.assertIn("domain_status", inspect.getdoc(senddart.Inboxes.create))
        for method in (senddart.Inboxes.Threads.reply, senddart.Inboxes.Drafts.send):
            self.assertIn("suppressed", inspect.getdoc(method))
        for method in (senddart.Inboxes.Threads.forward, senddart.Inboxes.Drafts.send,
                       senddart.Emails.Receiving.forward):
            self.assertIn("skipped_attachments", inspect.getdoc(method))
        for method in (senddart.Emails.Receiving.forward, senddart.Emails.Receiving.reply):
            self.assertIn("full-access key", inspect.getdoc(method))


class TestBatchItemErrors(_WireTestCase):
    LEFT = [{"index": 1, "name": "validation_error", "message": "Recipient is suppressed."}]

    def test_a_200_batch_result_keeps_errors(self):
        result, _, _, _ = self.wire(
            lambda: senddart.Batch.send([]), [(200, {"data": [{"id": "em_1"}], "errors": self.LEFT}, {})]
        )
        self.assertEqual(result["errors"], self.LEFT)

    def test_a_partial_failure_exposes_errors_and_failed_index_and_is_not_retried(self):
        senddart.max_retries = 2
        body = {"statusCode": 429, "name": "daily_quota_exceeded", "message": "Daily quota reached.",
                "sent": [{"id": "em_1"}], "sent_count": 1, "failed_index": 2, "errors": self.LEFT}
        err, requests, _, _ = self.wire(
            lambda: senddart.Emails.batch([], {"idempotency_key": "b-1"}), [(429, body, {"Retry-After": "0"}), OK]
        )
        self.assertEqual(len(requests), 1)
        self.assertEqual((err.failed_index, err.errors, err.sent_count), (2, self.LEFT, 1))

    def test_errors_and_failed_index_are_empty_elsewhere(self):
        err, _, _, _ = self.wire(lambda: senddart.Domains.list(),
                                 [(422, {"statusCode": 422, "name": "validation_error", "message": "bad",
                                         "errors": "not a list", "failed_index": True}, {})])
        self.assertEqual((err.errors, err.failed_index), ([], None))


# ---- allow_partial, run_limit_reached, CSV import rows, contact domain ----

class TestRunLimitsAndContactDomain(RecordingTestCase):
    def test_contact_segment_and_topic_calls_take_domain(self):
        senddart.Contacts.list_segments("ada@x.com", {"domain": "acme.com", "limit": 5})
        self.assertCall("GET", "/contacts/ada%40x.com/segments?limit=5&domain=acme.com")
        senddart.Contacts.get_topics("ada@x.com", {"domain": "acme.com"})
        self.assertCall("GET", "/contacts/ada%40x.com/topics?domain=acme.com")
        senddart.Contacts.add_to_segment("ada@x.com", "seg_1", domain="acme.com")
        self.assertCall("POST", "/contacts/ada%40x.com/segments/seg_1?domain=acme.com")
        senddart.Contacts.remove_from_segment("ada@x.com", "seg_1", "acme.com")
        self.assertCall("DELETE", "/contacts/ada%40x.com/segments/seg_1?domain=acme.com")
        body = {"topics": [{"id": "t1", "subscription": "opt_out"}], "domain": "acme.com"}
        senddart.Contacts.update_topics("ada@x.com", body)
        self.assertCall("PATCH", "/contacts/ada%40x.com/topics", body)

        # Without domain every call is what it was.
        senddart.Contacts.list_segments("c1")
        self.assertCall("GET", "/contacts/c1/segments")
        senddart.Contacts.get_topics("c1", {"limit": 2, "after": "t9"})
        self.assertCall("GET", "/contacts/c1/topics?limit=2&after=t9")
        senddart.Contacts.add_to_segment("c1", "seg_1")
        self.assertCall("POST", "/contacts/c1/segments/seg_1")

    def test_allow_partial_is_forwarded_and_documented(self):
        senddart.Automations.update("a1", {"status": "enabled", "allow_partial": True})
        self.assertCall("PATCH", "/automations/a1", {"status": "enabled", "allow_partial": True})
        self.assertIn("allow_partial", senddart.Automations.UpdateParams.__annotations__)
        self.assertIn("insufficient_automation_runs", inspect.getdoc(senddart.Automations.update))
        self.assertIn("run_limit_reached", inspect.getdoc(senddart.Events.send))
        doc = inspect.getdoc(senddart.Contacts.import_csv)
        self.assertIn("bad_rows", doc)
        self.assertIn("duplicate_rows", doc)
        sheet = inspect.getdoc(senddart.Audiences.import_sheet)
        self.assertIn("bad_rows", sheet)
        self.assertIn("duplicate_rows", sheet)
        self.assertIn("segment_skipped", sheet)


class TestInsufficientRunsError(_WireTestCase):
    def test_the_409_keeps_contacts_and_runs_left(self):
        senddart.max_retries = 2
        body = {"statusCode": 409, "name": "insufficient_automation_runs", "message": "Upgrade, or allow_partial.",
                "contacts": 1200, "runs_left": 300}
        err, requests, _, _ = self.wire(lambda: senddart.Automations.update("a1", {"status": "enabled"}), [(409, body, {}), OK])
        self.assertEqual((err.status_code, err.name, err.contacts, err.runs_left),
                         (409, "insufficient_automation_runs", 1200, 300))
        self.assertEqual(len(requests), 1)
        other, _, _, _ = self.wire(lambda: senddart.Domains.list(), [(422, {"name": "validation_error", "contacts": "many"}, {})])
        self.assertEqual((other.contacts, other.runs_left), (None, None))


# ---- Template list filters ----

class TestTemplateFilters(RecordingTestCase):
    def test_list_forwards_search_and_status(self):
        senddart.Templates.list({"search": "welcome & co", "status": "published", "folder_id": "root", "limit": 5})
        self.assertCall("GET", "/templates?limit=5&folder_id=root&search=welcome+%26+co&status=published")
        senddart.Templates.list()
        self.assertCall("GET", "/templates")


# ---- SD6: inline (legacy) follow-ups ----

class TestLegacyFollowups(RecordingTestCase):
    def test_mode_comes_through_and_the_follow_up_methods_say_legacy_is_404(self):
        self.response = {"object": "campaign", "id": "c1", "followups": [
            {"id": "f1", "condition": "not_opened", "delay": "2 days", "mode": "legacy"},
            {"id": "f2", "condition": "opened", "delay": "1 day", "mode": "manual"},
        ]}
        campaign = senddart.Campaigns.get("c1")
        self.assertEqual([f["mode"] for f in campaign["followups"]], ["legacy", "manual"])
        for name in ("get", "create_followup", "get_followup", "update_followup", "remove_followup"):
            doc = inspect.getdoc(getattr(senddart.Campaigns, name))
            self.assertRegex(doc, r'(?s)legacy.*404', name)


if __name__ == "__main__":
    unittest.main()
