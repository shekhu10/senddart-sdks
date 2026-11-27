"""Phase-2 endpoints: suppressions, usage, email metrics/share, webhook events,
campaign recipients/clicked links, event get, run cancel, and new filters.
1.3.0: reputation (sending capacity + error detail), tracking_active and the
"none" tracking-health status."""

import io
import json
import unittest
import urllib.error
from pathlib import Path
from unittest import mock

import senddart
from senddart import http_client

from .helpers import RecordingTestCase

SUPP = {"object": "suppression", "id": "12", "email": "a@x.com", "origin": "manual",
        "domain": None, "created_at": "2026-11-21T00:00:00.000Z"}


class TestSuppressions(RecordingTestCase):
    def test_create(self):
        self.response = SUPP
        out = senddart.Suppressions.create({"email": "a@x.com"})
        self.assertCall("POST", "/suppressions", {"email": "a@x.com"})
        self.assertEqual(out["origin"], "manual")
        self.assertIsNone(out["domain"])

    def test_list_filters(self):
        senddart.Suppressions.list()
        self.assertCall("GET", "/suppressions")
        senddart.Suppressions.list({
            "limit": 10, "after": "12", "origin": "bounce", "search": "x.com",
            "created_after": "2026-11-01T00:00:00Z", "created_before": "2026-11-20T00:00:00Z",
        })
        self.assertCall(
            "GET",
            "/suppressions?limit=10&after=12&origin=bounce&search=x.com"
            "&created_after=2026-11-01T00%3A00%3A00Z&created_before=2026-11-20T00%3A00%3A00Z",
        )

    def test_get_and_remove_by_email_are_escaped(self):
        senddart.Suppressions.get("12")
        self.assertCall("GET", "/suppressions/12")
        senddart.Suppressions.get("a+b@x.com")
        self.assertCall("GET", "/suppressions/a%2Bb%40x.com")
        self.response = {"object": "suppression", "id": "12", "email": "a@x.com", "deleted": True}
        out = senddart.Suppressions.remove("a@x.com")
        self.assertCall("DELETE", "/suppressions/a%40x.com")
        self.assertTrue(out["deleted"])

    def test_batch(self):
        self.response = {"object": "list", "data": [SUPP],
                         "skipped": [{"email": "bad", "reason": "invalid"}]}
        out = senddart.Suppressions.batch_add({"emails": ["a@x.com", "bad"]})
        self.assertCall("POST", "/suppressions/batch/add", {"emails": ["a@x.com", "bad"]})
        self.assertEqual(out["skipped"][0]["reason"], "invalid")
        senddart.Suppressions.batch_remove({"ids": ["12"], "emails": ["b@x.com"]})
        self.assertCall("POST", "/suppressions/batch/remove", {"ids": ["12"], "emails": ["b@x.com"]})


class TestUsage(RecordingTestCase):
    def test_get(self):
        self.response = {"object": "usage", "transactional": {"monthly": {"used": 3, "limit": None}}}
        out = senddart.Usage.get()
        self.assertCall("GET", "/usage")
        self.assertIsNone(out["transactional"]["monthly"]["limit"])


FIXTURES = Path(__file__).parent / "fixtures"


def _fixture(name):
    return json.loads((FIXTURES / name).read_text())


class TestReputation(RecordingTestCase):
    def test_get(self):
        self.response = {"object": "sending_capacity", "domains": []}
        out = senddart.Reputation.get()
        self.assertCall("GET", "/reputation")
        self.assertEqual(out["object"], "sending_capacity")

    def test_known_values_are_plain_strings(self):
        self.assertIn("complaint_throttle", senddart.Reputation.REASONS)
        self.assertIn("duplicate_send", senddart.Reputation.REASONS)
        self.assertEqual(senddart.Reputation.STATUSES,
                         ("healthy", "watch", "throttled", "paused", "blocked"))
        self.assertTrue(all(isinstance(v, str) for v in senddart.Reputation.LIFTED_BY))


class TestEmailsPhase2(RecordingTestCase):
    def test_list_new_filters(self):
        senddart.Emails.list({"statuses": ["bounced", "failed"], "api_key_id": "41", "query": "acme"})
        self.assertCall("GET", "/emails?statuses=bounced%2Cfailed&api_key_id=41&query=acme")
        senddart.Emails.list({"status": "sent", "statuses": "opened,clicked"})
        self.assertCall("GET", "/emails?status=sent&statuses=opened%2Cclicked")

    def test_existing_list_filters_unchanged(self):
        senddart.Emails.list({"limit": 5, "campaign_id": "c_1", "folder": "sent"})
        self.assertCall("GET", "/emails?limit=5&campaign_id=c_1&folder=sent")

    def test_metrics(self):
        self.response = {"object": "list", "start_date": "2026-11-01", "end_date": "2026-11-07",
                         "dimensions": ["period"], "data": [{"period": "2026-11-01", "sent": 4}]}
        out = senddart.Emails.metrics({
            "start_date": "2026-11-01", "end_date": "2026-11-07",
            "dimensions": ["period", "domain"], "domain_id": ["d_1", "d_2"],
        })
        self.assertCall(
            "GET",
            "/emails/metrics?start_date=2026-11-01&end_date=2026-11-07"
            "&dimensions=period%2Cdomain&domain_id=d_1%2Cd_2",
        )
        self.assertEqual(out["data"][0]["sent"], 4)
        senddart.Emails.metrics()
        self.assertCall("GET", "/emails/metrics")

    def test_share(self):
        self.response = {"object": "email_share", "email_id": "em_1",
                         "url": "https://www.senddart.com/share/x", "expires_at": "2026-11-23T00:00:00Z"}
        out = senddart.Emails.share("em_1")
        self.assertCall("POST", "/emails/em_1/share")
        self.assertEqual(out["object"], "email_share")

    def test_receiving_list_filters(self):
        senddart.Emails.Receiving.list({
            "received_for": "me@x.com", "search": "invoice",
            "created_after": "2026-11-01", "created_before": "2026-11-02",
        })
        self.assertCall(
            "GET",
            "/emails/receiving?received_for=me%40x.com&search=invoice"
            "&created_after=2026-11-01&created_before=2026-11-02",
        )
        senddart.Emails.Receiving.list({"query": "refund", "limit": 5})
        self.assertCall("GET", "/emails/receiving?limit=5&query=refund")


class TestWebhookEvents(RecordingTestCase):
    def test_list_events(self):
        self.response = {"object": "list", "has_more": True,
                         "data": [{"object": "webhook_event", "id": "msg_1", "status": "failed"}]}
        out = senddart.Webhooks.list_events("5", {"status": "failed", "type": "email.bounced",
                                                  "limit": 50, "after": "msg_0"})
        self.assertCall("GET", "/webhooks/5/events?limit=50&after=msg_0&status=failed&type=email.bounced")
        self.assertTrue(out["has_more"])
        senddart.Webhooks.list_events("5")
        self.assertCall("GET", "/webhooks/5/events")

    def test_get_attempts_replay(self):
        senddart.Webhooks.get_event("5", "msg_1")
        self.assertCall("GET", "/webhooks/5/events/msg_1")
        senddart.Webhooks.list_event_attempts("5", "msg_1")
        self.assertCall("GET", "/webhooks/5/events/msg_1/attempts")
        self.response = {"object": "webhook_event_replay", "id": "msg_1",
                         "attempt": {"object": "webhook_event_attempt", "attempt": 2},
                         "event": {"object": "webhook_event", "id": "msg_1"}}
        out = senddart.Webhooks.replay_event("5", "msg_1")
        self.assertCall("POST", "/webhooks/5/events/msg_1/replay")
        self.assertEqual(out["attempt"]["attempt"], 2)


class TestCampaignsPhase2(RecordingTestCase):
    def test_recipients(self):
        self.response = {"object": "list", "has_more": False,
                         "data": [{"object": "campaign_recipient", "id": "9", "open_count": 2}]}
        out = senddart.Campaigns.recipients("c_1", {"type": "opened", "limit": 50, "after": "8"})
        self.assertCall("GET", "/campaigns/c_1/recipients?type=opened&limit=50&after=8")
        self.assertEqual(out["data"][0]["open_count"], 2)
        senddart.Campaigns.recipients("c_1")
        self.assertCall("GET", "/campaigns/c_1/recipients")

    def test_clicked_links(self):
        self.response = {"object": "list", "data": [{"object": "campaign_link", "url": "https://a", "clicks": 3}]}
        out = senddart.Campaigns.clicked_links("c_1", {"limit": 10})
        self.assertCall("GET", "/campaigns/c_1/clicked-links?limit=10")
        self.assertEqual(out["data"][0]["clicks"], 3)
        senddart.Campaigns.clicked_links("c_1")
        self.assertCall("GET", "/campaigns/c_1/clicked-links")


class TestEventsAutomationsTemplatesContacts(RecordingTestCase):
    def test_event_get_by_id_or_name(self):
        senddart.Events.get("evt_1")
        self.assertCall("GET", "/events/evt_1")
        senddart.Events.get("signup.completed")
        self.assertCall("GET", "/events/signup.completed")

    def test_cancel_run(self):
        self.response = {"object": "automation_run", "id": "r_1", "automation_id": "a_1",
                         "status": "cancelled", "cancelled": True}
        out = senddart.Automations.cancel_run("a_1", "r_1")
        self.assertCall("POST", "/automations/a_1/runs/r_1/cancel")
        self.assertTrue(out["cancelled"])

    def test_runs_filters(self):
        senddart.Automations.runs("a_1", {
            "status": ["running", "cancelled"], "created_after": "2026-11-01T00:00:00Z",
            "created_before": "2026-11-02T00:00:00Z", "limit": 5,
        })
        self.assertCall(
            "GET",
            "/automations/a_1/runs?limit=5&status=running%2Ccancelled"
            "&created_after=2026-11-01T00%3A00%3A00Z&created_before=2026-11-02T00%3A00%3A00Z",
        )

    def test_templates_folder_filter(self):
        senddart.Templates.list({"folder_id": "root", "limit": 10})
        self.assertCall("GET", "/templates?limit=10&folder_id=root")
        senddart.Templates.list()
        self.assertCall("GET", "/templates")

    def test_import_and_preview_mapping(self):
        mapping = {"E-mail": "email", "Notes": "ignore"}
        senddart.Contacts.preview_import({"audience_id": "aud_1", "storage_key": "k", "mapping": mapping})
        self.assertCall("POST", "/audiences/aud_1/contacts/import/preview",
                        {"storage_key": "k", "mapping": mapping})
        senddart.Contacts.preview_import({"audience_id": "aud_1", "storage_key": "k"})
        self.assertCall("POST", "/audiences/aud_1/contacts/import/preview", {"storage_key": "k"})
        senddart.Contacts.import_csv({"audience_id": "aud_1", "csv": "E-mail\na@b.com", "mapping": mapping})
        self.assertCall("POST", "/audiences/aud_1/contacts/import",
                        {"csv": "E-mail\na@b.com", "mapping": mapping})


class _FakeResponse:
    def __init__(self, body):
        self._body = body

    def read(self):
        return self._body

    def __enter__(self):
        return self

    def __exit__(self, *args):
        return False


class TestWireLevel(unittest.TestCase):
    """Through the real HTTP layer: query encoding, JSON parsing, error name."""

    def setUp(self):
        senddart.api_key = "mb_test_key"
        senddart.base_url = http_client.DEFAULT_BASE_URL
        self.addCleanup(setattr, senddart, "api_key", None)

    def test_suppression_list_round_trip(self):
        captured = {}
        body = {"object": "list", "has_more": False, "data": [SUPP]}

        def fake_open(req, **kwargs):
            captured["req"] = req
            return _FakeResponse(json.dumps(body).encode())

        with mock.patch("senddart.http_client._opener.open", side_effect=fake_open):
            out = senddart.Suppressions.list({"origin": "unsubscribe"})
        self.assertEqual(captured["req"].get_method(), "GET")
        self.assertEqual(captured["req"].full_url,
                         "https://www.senddart.com/api/suppressions?origin=unsubscribe")
        self.assertEqual(out, body)

    def test_sending_key_creating_a_key_raises_restricted_api_key(self):
        err_body = json.dumps({"statusCode": 401, "name": "restricted_api_key",
                               "message": "This API key is restricted to only send emails."}).encode()

        def fake_open(req, **kwargs):
            raise urllib.error.HTTPError(req.full_url, 401, "Unauthorized", {}, io.BytesIO(err_body))

        with mock.patch("senddart.http_client._opener.open", side_effect=fake_open):
            with self.assertRaises(senddart.SendDartError) as ctx:
                senddart.ApiKeys.create({"name": "x"})
        self.assertEqual(ctx.exception.status_code, 401)
        self.assertEqual(ctx.exception.name, "restricted_api_key")

    def _get(self, body, call):
        captured = {}

        def fake_open(req, **kwargs):
            captured["req"] = req
            return _FakeResponse(json.dumps(body).encode())

        with mock.patch("senddart.http_client._opener.open", side_effect=fake_open):
            out = call()
        self.assertEqual(captured["req"].get_method(), "GET")
        return out, captured["req"].full_url

    def test_reputation_get_parses_the_fixture(self):
        out, url = self._get(_fixture("reputation_get_example.json"), senddart.Reputation.get)
        self.assertEqual(url, "https://www.senddart.com/api/reputation")
        self.assertEqual(out["object"], "sending_capacity")
        self.assertEqual(out["support_email"], "support@senddart.com")

        account = out["account"]
        self.assertEqual(account["scope"], "account")
        self.assertNotIn("domain_id", account)
        self.assertEqual((account["status"], account["label"]), ("healthy", "Warming up"))
        self.assertEqual((account["stage"], account["max_stage"]), (2, 4))
        self.assertEqual(account["reason"], "warming_up")
        self.assertIsNone(account["cause"])
        self.assertIs(account["sending"], True)
        self.assertEqual(account["first_send_at"], "2026-11-14T09:00:00.000Z")
        self.assertTrue(account["summary"].startswith("Stage 2 of 4"))
        self.assertEqual(account["hourly"], {"limit": 300, "used": 25, "remaining": 275,
                                             "resets_at": "2026-11-18T09:12:40.000Z"})
        self.assertEqual((account["daily"]["limit"], account["daily"]["used"],
                          account["daily"]["remaining"]), (2000, 98, 1902))
        nxt = account["next_stage"]
        self.assertEqual((nxt["stage"], nxt["hourly_limit"], nxt["daily_limit"]), (3, 1000, 10000))
        self.assertEqual(nxt["requires"], {"days_since_first_send": 7, "accepted_emails": 2000})
        self.assertEqual(nxt["progress"], {"days_since_first_send": 4, "accepted_emails": 1025})
        self.assertEqual(account["lifted_by"], "next_stage")
        self.assertIn("Stage 3", account["lifts_when"])

        self.assertEqual(len(out["domains"]), 1)
        domain = out["domains"][0]
        self.assertEqual(domain["scope"], "domain")
        self.assertEqual(domain["domain_id"], "4ef9a417-02e9-4d39-ad75-9611e0fcc33c")
        self.assertEqual((domain["domain_name"], domain["domain_key"]), ("example.com", "example.com"))
        self.assertEqual((domain["status"], domain["reason"], domain["cause"]),
                         ("throttled", "complaint_throttle", "complaints"))
        self.assertEqual((domain["hourly"]["limit"], domain["hourly"]["remaining"]), (25, 0))
        self.assertEqual((domain["daily"]["limit"], domain["daily"]["remaining"]), (100, 2))
        self.assertIsNone(domain["next_stage"])
        self.assertEqual(domain["lifted_by"], "recovery")
        self.assertIn("24 hours", domain["lifts_when"])

    def test_reputation_get_keeps_unlimited_windows_and_unknown_values(self):
        body = _fixture("reputation_get_example.json")
        body["account"]["hourly"] = {"limit": None, "used": 0, "remaining": None, "resets_at": None}
        body["account"]["status"] = "some_future_status"
        body["account"]["lifted_by"] = None
        body["account"]["lifts_when"] = None
        body["account"]["first_send_at"] = None
        out, _ = self._get(body, senddart.Reputation.get)
        self.assertIsNone(out["account"]["hourly"]["limit"])
        self.assertIsNone(out["account"]["hourly"]["remaining"])
        self.assertEqual(out["account"]["status"], "some_future_status")
        self.assertIsNone(out["account"]["lifted_by"])
        self.assertIsNone(out["account"]["first_send_at"])

    def _reputation_error(self, body):
        senddart.max_retries = 0
        self.addCleanup(setattr, senddart, "max_retries", None)
        raw = json.dumps(body).encode()

        def fake_open(req, **kwargs):
            raise urllib.error.HTTPError(req.full_url, 429, "Too Many Requests", {}, io.BytesIO(raw))

        with mock.patch("senddart.http_client._opener.open", side_effect=fake_open):
            with self.assertRaises(senddart.SendDartError) as ctx:
                senddart.Emails.send({"from": "a@example.com", "to": "b@y.com", "subject": "s", "text": "t"})
        return ctx.exception

    def test_reputation_limit_error_exposes_every_new_field(self):
        e = self._reputation_error(_fixture("reputation_error_example.json"))
        self.assertEqual((e.status_code, e.name), (429, "reputation_limit_exceeded"))
        rep = e.reputation
        # 1.2.0 fields
        self.assertIs(rep["retryable"], True)
        self.assertEqual((rep["scope"], rep["status"]), ("tenant", "throttled"))
        self.assertEqual((rep["hourly_limit"], rep["daily_limit"]), (25, 100))
        self.assertEqual((rep["hourly_used"], rep["daily_used"]), (25, 60))
        self.assertEqual(rep["retry_at"], "2026-11-18T14:05:02.000Z")
        # 1.3.0 fields
        self.assertEqual(rep["reason"], "complaint_throttle")
        self.assertEqual(rep["cause"], "complaints")
        self.assertEqual((rep["stage"], rep["max_stage"]), (2, 4))
        self.assertEqual(rep["requested"], 1)
        self.assertEqual(rep["limit_window"], "hourly")
        self.assertIn("next_stage", rep)
        self.assertIsNone(rep["next_stage"])
        self.assertEqual(rep["lifted_by"], "recovery")
        self.assertIn("24 hours", rep["lifts_when"])
        self.assertIn(rep["reason"], senddart.Reputation.REASONS)

    def test_reputation_error_next_stage_has_the_capacity_shape(self):
        body = _fixture("reputation_error_example.json")
        body["reputation"].update({
            "retryable": False, "reason": "warming_up", "cause": None, "limit_window": "daily",
            "lifted_by": "next_stage", "support_email": "support@senddart.com",
            "next_stage": _fixture("reputation_get_example.json")["account"]["next_stage"],
        })
        rep = self._reputation_error(body).reputation
        self.assertIsNone(rep["cause"])
        self.assertEqual(rep["limit_window"], "daily")
        self.assertEqual(rep["support_email"], "support@senddart.com")
        self.assertEqual(rep["next_stage"]["stage"], 3)
        self.assertEqual(rep["next_stage"]["requires"]["accepted_emails"], 2000)
        self.assertEqual(rep["next_stage"]["progress"]["days_since_first_send"], 4)

    def test_domain_tracking_active_parses(self):
        body = {"object": "domain", "id": "d_1", "name": "example.com", "open_tracking": True,
                "click_tracking": True, "tracking_subdomain": "email", "tracking_active": True}
        out, url = self._get(body, lambda: senddart.Domains.get("d_1"))
        self.assertEqual(url, "https://www.senddart.com/api/domains/d_1")
        self.assertIs(out["tracking_active"], True)
        body.update(tracking_subdomain=None, tracking_active=False)
        out, _ = self._get({"object": "list", "data": [body]}, senddart.Domains.list)
        self.assertIs(out["data"][0]["tracking_active"], False)

    def test_tracking_health_none_parses(self):
        body = {"custom_host": None, "status": "none", "checked_at": "2026-11-27T00:00:00.000Z"}
        out, url = self._get(body, lambda: senddart.Domains.tracking_health("d_1"))
        self.assertEqual(url, "https://www.senddart.com/api/domains/d_1/tracking-health")
        self.assertEqual(out["status"], "none")
        self.assertIsNone(out["custom_host"])
        # Older servers still answer "shared".
        out, _ = self._get(dict(body, status="shared"), lambda: senddart.Domains.tracking_health("d_1"))
        self.assertEqual(out["status"], "shared")
