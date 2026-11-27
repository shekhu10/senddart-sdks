import senddart

from .helpers import RecordingTestCase


class TestCampaigns(RecordingTestCase):
    def test_create_domain_first(self):
        params = {
            "domain": "acme.com",
            "from": "Acme <hello@acme.com>",
            "subject": "Launch",
            "html": "<p>New!</p>",
            "segment_id": "seg_1",
        }
        senddart.Campaigns.create(params)
        self.assertCall("POST", "/campaigns", params)

    def test_get(self):
        senddart.Campaigns.get("cmp_1")
        self.assertCall("GET", "/campaigns/cmp_1")

    def test_list_pagination(self):
        senddart.Campaigns.list({"limit": 25, "after": "cmp_9"})
        self.assertCall("GET", "/campaigns?limit=25&after=cmp_9")

    def test_update(self):
        senddart.Campaigns.update("cmp_1", {"subject": "New subject"})
        self.assertCall("PATCH", "/campaigns/cmp_1", {"subject": "New subject"})

    def test_send_now_defaults_to_empty_body(self):
        senddart.Campaigns.send("cmp_1")
        self.assertCall("POST", "/campaigns/cmp_1/send", {})

    def test_send_scheduled(self):
        senddart.Campaigns.send("cmp_1", {"scheduled_at": "2026-08-01T09:00:00Z"})
        self.assertCall(
            "POST", "/campaigns/cmp_1/send", {"scheduled_at": "2026-08-01T09:00:00Z"}
        )

    def test_cancel(self):
        senddart.Campaigns.cancel("cmp_1")
        self.assertCall("POST", "/campaigns/cmp_1/cancel")

    def test_stats(self):
        senddart.Campaigns.stats("cmp_1")
        self.assertCall("GET", "/campaigns/cmp_1/stats")

    def test_engagement(self):
        senddart.Campaigns.engagement("cmp_1")
        self.assertCall("GET", "/campaigns/cmp_1/engagement")

    def test_ab(self):
        senddart.Campaigns.ab("cmp_1")
        self.assertCall("GET", "/campaigns/cmp_1/ab")

    def test_remove(self):
        senddart.Campaigns.remove("cmp_1")
        self.assertCall("DELETE", "/campaigns/cmp_1")

    def test_update_name_only_rename(self):
        senddart.Campaigns.update("cmp_1", {"name": "Spring launch (sent)"})
        self.assertCall("PATCH", "/campaigns/cmp_1", {"name": "Spring launch (sent)"})

    def test_duplicate(self):
        self.response = {"object": "campaign", "id": "cmp_2", "name": "Launch (copy)"}
        result = senddart.Campaigns.duplicate("cmp_1")
        self.assertCall("POST", "/campaigns/cmp_1/duplicate")
        self.assertEqual(result["id"], "cmp_2")

    def test_test_send_with_idempotency_key(self):
        self.response = {"object": "email", "id": "em_1", "to": ["a@acme.com", "b@acme.com"]}
        result = senddart.Campaigns.test(
            "cmp_1", {"to": ["a@acme.com", "b@acme.com"]}, {"idempotency_key": "test-1"}
        )
        self.assertCall(
            "POST", "/campaigns/cmp_1/test", {"to": ["a@acme.com", "b@acme.com"]},
            {"idempotency_key": "test-1"},
        )
        self.assertEqual(result["to"], ["a@acme.com", "b@acme.com"])

    def test_test_send_comma_separated(self):
        senddart.Campaigns.test("cmp_1", {"to": "a@acme.com, b@acme.com"})
        self.assertCall("POST", "/campaigns/cmp_1/test", {"to": "a@acme.com, b@acme.com"})

    def test_save_as_template(self):
        self.response = {"object": "template", "id": "tmpl_1", "name": "Launch"}
        self.assertEqual(senddart.Campaigns.save_as_template("cmp_1")["object"], "template")
        self.assertCall("POST", "/campaigns/cmp_1/template")

    def test_continue_sending(self):
        self.response = {"id": "cmp_1", "status": "queued", "remaining": 1200}
        self.assertEqual(senddart.Campaigns.continue_sending("cmp_1")["remaining"], 1200)
        self.assertCall("POST", "/campaigns/cmp_1/continue")

    def test_bounced_contacts_preview_then_remove(self):
        version = "a" * 64
        self.response = {"count": 3, "sample": ["x@acme.com"], "version": version}
        preview = senddart.Campaigns.bounced_contacts("cmp_1")
        self.assertCall("GET", "/campaigns/cmp_1/bounced-contacts")
        self.response = {"removed": 3}
        result = senddart.Campaigns.remove_bounced_contacts("cmp_1", {"version": preview["version"]})
        self.assertCall("POST", "/campaigns/cmp_1/bounced-contacts", {"version": version})
        self.assertEqual(result, {"removed": 3})

    def test_batches(self):
        self.response = {"remaining_count": 0, "current_batch_id": None, "can_send": False,
                         "history_complete": True, "in_progress": False, "data": []}
        self.assertIsNone(senddart.Campaigns.batches("cmp_1")["current_batch_id"])
        self.assertCall("GET", "/campaigns/cmp_1/batches")

    def test_followups_lifecycle(self):
        body = {"condition": "opened", "delay_days": 2, "delay_hours": 0,
                "html": "<p>Did you see this?</p>", "subject": ""}
        senddart.Campaigns.create_followup("cmp_1", body)
        self.assertCall("POST", "/campaigns/cmp_1/followups", body)
        senddart.Campaigns.get_followup("cmp_1", "cfu_1")
        self.assertCall("GET", "/campaigns/cmp_1/followups/cfu_1")
        update = dict(body, delay_hours=6, resend_previously_sent=True)
        senddart.Campaigns.update_followup("cmp_1", "cfu_1", update)
        self.assertCall("PATCH", "/campaigns/cmp_1/followups/cfu_1", update)
        self.response = {"object": "campaign_followup", "id": "cfu_1", "canceled": True}
        self.assertTrue(senddart.Campaigns.remove_followup("cmp_1", "cfu/1")["canceled"])
        self.assertCall("DELETE", "/campaigns/cmp_1/followups/cfu%2F1")
        self.response = {"object": "campaign_followup", "id": "cfu_1", "status": "scheduled"}
        self.assertEqual(senddart.Campaigns.retry_followup("cmp_1", "cfu/1")["status"], "scheduled")
        self.assertCall("POST", "/campaigns/cmp_1/followups/cfu%2F1/retry")
