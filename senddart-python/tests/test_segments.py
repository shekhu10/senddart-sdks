import senddart

from .helpers import RecordingTestCase


class TestSegments(RecordingTestCase):
    def test_create_domain_required_in_body(self):
        params = {"domain": "acme.com", "name": "VIP", "filter": {"status": "subscribed"}}
        senddart.Segments.create(params)
        self.assertCall("POST", "/segments", params)

    def test_get(self):
        senddart.Segments.get("seg_1")
        self.assertCall("GET", "/segments/seg_1")

    def test_list_domain_scoped(self):
        senddart.Segments.list({"domain": "acme.com", "limit": 10, "after": "seg_9"})
        self.assertCall("GET", "/segments?domain=acme.com&limit=10&after=seg_9")

    def test_list_requires_domain(self):
        with self.assertRaises(KeyError):
            senddart.Segments.list({})

    def test_contacts_preview(self):
        senddart.Segments.contacts("seg_1")
        self.assertCall("GET", "/segments/seg_1/contacts")

    def test_contacts_preview_paginated(self):
        senddart.Segments.contacts("seg_1", {"limit": 100, "after": "con_9"})
        self.assertCall("GET", "/segments/seg_1/contacts?limit=100&after=con_9")

    def test_update(self):
        senddart.Segments.update("seg_1", {"name": "VIP+"})
        self.assertCall("PATCH", "/segments/seg_1", {"name": "VIP+"})

    def test_remove(self):
        senddart.Segments.remove("seg_1")
        self.assertCall("DELETE", "/segments/seg_1")


class TestTopics(RecordingTestCase):
    def test_create_domain_required_in_body(self):
        params = {"domain": "acme.com", "name": "Product updates", "default_subscription": "opt_in"}
        senddart.Topics.create(params)
        self.assertCall("POST", "/topics", params)

    def test_list_domain_scoped(self):
        senddart.Topics.list({"domain": "acme.com", "limit": 50})
        self.assertCall("GET", "/topics?domain=acme.com&limit=50")

    def test_get_update_remove(self):
        senddart.Topics.get("top_1")
        self.assertCall("GET", "/topics/top_1")
        senddart.Topics.update("top_1", {"visibility": "private"})
        self.assertCall("PATCH", "/topics/top_1", {"visibility": "private"})
        senddart.Topics.remove("top_1")
        self.assertCall("DELETE", "/topics/top_1")


class TestSegmentMove(RecordingTestCase):
    def test_move_one_contact(self):
        params = {"destination_id": "seg_2", "contact_id": "con_1"}
        senddart.Segments.move("seg_1", params)
        self.assertCall("POST", "/segments/seg_1/move", params)

    def test_move_all_preview_then_confirm(self):
        self.response = {"source_id": "seg_1", "destination_id": "seg_2", "source_name": "A",
                         "destination_name": "B", "count": 7, "preview": True, "moved": 0}
        preview = senddart.Segments.move("seg_1", {"destination_id": "seg_2", "all": True, "preview": True})
        self.assertCall("POST", "/segments/seg_1/move",
                        {"destination_id": "seg_2", "all": True, "preview": True})
        senddart.Segments.move("seg_1", {"destination_id": "seg_2", "all": True,
                                         "expected_count": preview["count"]})
        self.assertCall("POST", "/segments/seg_1/move",
                        {"destination_id": "seg_2", "all": True, "expected_count": 7})
