"""Usage resource — the account's meters and limits."""

from . import http_client


class Usage:
    """``senddart.Usage`` — the /usage endpoint (any key that can read)."""

    @classmethod
    def get(cls):
        """``{"object": "usage", "transactional": {"plan": {"id", "name"},
        "monthly": {"used", "limit", "received"}, "daily": {...},
        "webhook_endpoints": {"used", "limit"} | None}, "marketing": {"plan",
        "contacts": {"used", "limit"}, "segments": {...}, "broadcasts":
        "unlimited"}, "team": {"ai_credits", "automation_runs", "domains",
        "inboxes": {"used", "limit"}, "retention_days"}}``. A ``limit`` of
        ``None`` means unlimited. GET /usage"""
        return http_client.request("GET", "/usage")
