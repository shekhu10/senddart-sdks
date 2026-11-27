import senddart

from .helpers import RecordingTestCase

INBOX = {"object": "inbox", "id": "7", "address": "support@acme.com", "receiving": "ready"}
THREAD = {"object": "inbox_thread", "id": "t_1", "folder": "inbox", "labels": []}
SENT = {"object": "email", "id": "em_9", "inbox_id": "7", "thread_id": "t_1"}


class TestInboxes(RecordingTestCase):
    def test_create_and_parse(self):
        self.response = INBOX
        out = senddart.Inboxes.create({"email_address": "support@acme.com", "name": "Support"})
        self.assertCall("POST", "/inboxes", {"email_address": "support@acme.com", "name": "Support"})
        self.assertEqual(out["receiving"], "ready")

    def test_list_get_update_remove(self):
        senddart.Inboxes.list()
        self.assertCall("GET", "/inboxes")
        senddart.Inboxes.list({"limit": 5, "after": "3"})
        self.assertCall("GET", "/inboxes?limit=5&after=3")
        senddart.Inboxes.get("7")
        self.assertCall("GET", "/inboxes/7")
        senddart.Inboxes.update("7", {"view_mode": "board"})
        self.assertCall("PATCH", "/inboxes/7", {"view_mode": "board"})
        self.response = {"object": "inbox", "id": "7", "deleted": True}
        self.assertTrue(senddart.Inboxes.remove("7")["deleted"])
        self.assertCall("DELETE", "/inboxes/7")

    def test_path_ids_are_escaped(self):
        senddart.Inboxes.Threads.get("7", "../x")
        self.assertCall("GET", "/inboxes/7/threads/..%2Fx")


class TestInboxLabels(RecordingTestCase):
    def test_crud(self):
        self.response = {"object": "inbox_label", "id": "l_1", "inbox_id": "7",
                         "name": "Billing", "color": "amber", "threads": 0}
        out = senddart.Inboxes.Labels.create("7", {"name": "Billing", "color": "amber"})
        self.assertCall("POST", "/inboxes/7/labels", {"name": "Billing", "color": "amber"})
        self.assertEqual(out["threads"], 0)
        senddart.Inboxes.Labels.list("7")
        self.assertCall("GET", "/inboxes/7/labels")
        senddart.Inboxes.Labels.update("7", "l_1", {"color": "red"})
        self.assertCall("PATCH", "/inboxes/7/labels/l_1", {"color": "red"})
        senddart.Inboxes.Labels.remove("7", "l_1")
        self.assertCall("DELETE", "/inboxes/7/labels/l_1")


class TestInboxThreads(RecordingTestCase):
    def test_list_serialises_filters(self):
        self.response = {"object": "list", "has_more": False, "data": [THREAD]}
        out = senddart.Inboxes.Threads.list("7", {
            "folder": "archive", "label": "l_1", "from": ["a@x.com", "b@x.com"],
            "unread": True, "start_date": "2026-11-01", "limit": 10, "after": "t_0",
        })
        self.assertCall(
            "GET",
            "/inboxes/7/threads?folder=archive&label=l_1&from=a%40x.com%2Cb%40x.com"
            "&start_date=2026-11-01&unread=true&limit=10&after=t_0",
        )
        self.assertEqual(out["data"][0]["id"], "t_1")
        senddart.Inboxes.Threads.list("7")
        self.assertCall("GET", "/inboxes/7/threads")

    def test_unread_false_is_lowercase(self):
        senddart.Inboxes.Threads.list("7", {"unread": False})
        self.assertCall("GET", "/inboxes/7/threads?unread=false")

    def test_search_is_its_own_route(self):
        senddart.Inboxes.Threads.search("7", {"query": "refund", "to": "me@acme.com", "end_date": "2026-11-20"})
        self.assertCall("GET", "/inboxes/7/threads/search?query=refund&to=me%40acme.com&end_date=2026-11-20")

    def test_get_update_remove(self):
        senddart.Inboxes.Threads.get("7", "t_1")
        self.assertCall("GET", "/inboxes/7/threads/t_1")
        senddart.Inboxes.Threads.update("7", "t_1", {"read": True, "assignee": None})
        self.assertCall("PATCH", "/inboxes/7/threads/t_1", {"read": True, "assignee": None})
        self.response = {"object": "inbox_thread", "id": "t_1", "inbox_id": "7",
                         "deleted": False, "folder": "trash"}
        out = senddart.Inboxes.Threads.remove("7", "t_1")
        self.assertCall("DELETE", "/inboxes/7/threads/t_1")
        self.assertEqual(out["folder"], "trash")

    def test_labels(self):
        senddart.Inboxes.Threads.add_labels("7", "t_1", {"labels": ["l_1"]})
        self.assertCall("POST", "/inboxes/7/threads/t_1/labels", {"labels": ["l_1"]})
        senddart.Inboxes.Threads.set_labels("7", "t_1", {"labels": []})
        self.assertCall("PUT", "/inboxes/7/threads/t_1/labels", {"labels": []})
        senddart.Inboxes.Threads.remove_label("7", "t_1", "l_1")
        self.assertCall("DELETE", "/inboxes/7/threads/t_1/labels/l_1")

    def test_emails(self):
        self.response = {"object": "list", "has_more": False,
                         "data": [{"object": "inbox_email", "id": "m_1", "direction": "in"}]}
        out = senddart.Inboxes.Threads.list_emails("7", "t_1")
        self.assertCall("GET", "/inboxes/7/threads/t_1/emails")
        self.assertEqual(out["data"][0]["direction"], "in")
        senddart.Inboxes.Threads.get_email("7", "t_1", "m_1")
        self.assertCall("GET", "/inboxes/7/threads/t_1/emails/m_1")

    def test_emails_page_with_limit_and_after(self):
        self.response = {"object": "list", "has_more": True,
                         "data": [{"object": "inbox_email", "id": "m_2", "direction": "out"}]}
        out = senddart.Inboxes.Threads.list_emails("7", "t_1", {"limit": 1, "after": "m_1"})
        self.assertCall("GET", "/inboxes/7/threads/t_1/emails?limit=1&after=m_1")
        self.assertIs(out["has_more"], True)
        senddart.Inboxes.Threads.list_emails("7", "t_1", {"limit": 50})
        self.assertCall("GET", "/inboxes/7/threads/t_1/emails?limit=50")
        senddart.Inboxes.Threads.list_emails("7", "t_1", {})
        self.assertCall("GET", "/inboxes/7/threads/t_1/emails")

    def test_reply_and_forward_with_idempotency(self):
        self.response = SENT
        out = senddart.Inboxes.Threads.reply(
            "7", "t_1", "m_1", {"html": "<p>Hi</p>", "reply_all": True},
            options={"idempotency_key": "r-1"},
        )
        self.assertCall(
            "POST", "/inboxes/7/threads/t_1/emails/m_1/reply",
            {"html": "<p>Hi</p>", "reply_all": True}, {"idempotency_key": "r-1"},
        )
        self.assertEqual(out["thread_id"], "t_1")
        senddart.Inboxes.Threads.forward("7", "t_1", "m_1", {"to": ["b@acme.com"]})
        self.assertCall("POST", "/inboxes/7/threads/t_1/emails/m_1/forward", {"to": ["b@acme.com"]})


class TestInboxDrafts(RecordingTestCase):
    def test_crud_and_send(self):
        senddart.Inboxes.Drafts.create("7")
        self.assertCall("POST", "/inboxes/7/drafts", {})
        senddart.Inboxes.Drafts.create("7", {"mode": "reply", "email_id": "m_1", "html": "<p>x</p>"})
        self.assertCall("POST", "/inboxes/7/drafts", {"mode": "reply", "email_id": "m_1", "html": "<p>x</p>"})
        senddart.Inboxes.Drafts.list("7", {"limit": 2})
        self.assertCall("GET", "/inboxes/7/drafts?limit=2")
        senddart.Inboxes.Drafts.get("7", "d_1")
        self.assertCall("GET", "/inboxes/7/drafts/d_1")
        senddart.Inboxes.Drafts.update("7", "d_1", {"subject": "Re: hi"})
        self.assertCall("PATCH", "/inboxes/7/drafts/d_1", {"subject": "Re: hi"})
        senddart.Inboxes.Drafts.remove("7", "d_1")
        self.assertCall("DELETE", "/inboxes/7/drafts/d_1")
        self.response = SENT
        out = senddart.Inboxes.Drafts.send("7", "d_1", {"idempotency_key": "s-1"})
        self.assertCall("POST", "/inboxes/7/drafts/d_1/send", None, {"idempotency_key": "s-1"})
        self.assertEqual(out["id"], "em_9")


class TestInboxAgent(RecordingTestCase):
    def test_get_and_update(self):
        self.response = {"object": "inbox_agent", "inbox_id": "7", "instructions": "",
                         "actions": [], "tone": {"length": 50, "register": 50},
                         "available_actions": ["suggest_reply"], "updated_at": None}
        out = senddart.Inboxes.Agent.get("7")
        self.assertCall("GET", "/inboxes/7/agent")
        self.assertEqual(out["tone"]["length"], 50)
        senddart.Inboxes.Agent.update("7", {"instructions": "Be brief.", "tone": {"register": 20}})
        self.assertCall("PATCH", "/inboxes/7/agent", {"instructions": "Be brief.", "tone": {"register": 20}})
