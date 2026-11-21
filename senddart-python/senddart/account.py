"""Account resource — the account the API key belongs to."""

from . import http_client


class Account:
    """``senddart.Account`` — the /user endpoint (read scope)."""

    @classmethod
    def get(cls):
        """The account the key belongs to: ``{"id" (int), "email", "plan"
        (the effective plan — a lapsed paid plan reads as its fallback),
        "stored_plan", "plan_expires_at" (ISO or None), "account_status"
        ('active' | 'suspended' | 'closed'), "timezone_name" (or None),
        "timezone_offset" (int or None), "created_at"}``. GET /user"""
        return http_client.request("GET", "/user")
