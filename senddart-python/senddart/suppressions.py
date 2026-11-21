"""Suppressions resource — the addresses SendDart will not send to.

A suppression is ``{"object": "suppression", "id" (a number as text),
"email", "origin" ('bounce' | 'complaint' | 'manual' | 'unsubscribe'),
"domain" (None for an account-wide row, else the sending domain),
"created_at"}``. Adding and removing raise the ``suppression.added`` /
``suppression.removed`` webhook events."""

from typing import List, TypedDict

from . import http_client
from .http_client import path_escape as _e, pick_query


class CreateParams(TypedDict):
    email: str


class ListParams(TypedDict, total=False):
    limit: int
    after: str  # suppression id cursor
    before: str  # suppression id cursor
    origin: str  # 'bounce' | 'complaint' | 'manual' | 'unsubscribe'
    search: str  # substring of the address
    created_after: str  # ISO 8601 (malformed: 422)
    created_before: str  # ISO 8601


class BatchAddParams(TypedDict):
    emails: List[str]  # at most 1,000


class BatchRemoveParams(TypedDict, total=False):
    ids: List[str]  # ids and/or emails, at most 1,000 in total
    emails: List[str]


class Suppressions:
    """``senddart.Suppressions`` — the /suppressions endpoints."""

    CreateParams = CreateParams
    ListParams = ListParams
    BatchAddParams = BatchAddParams
    BatchRemoveParams = BatchRemoveParams

    @classmethod
    def create(cls, params):
        """Suppress one address (origin ``manual``). Answers the suppression:
        201 when new, 200 with the existing row when already listed.
        POST /suppressions"""
        return http_client.request("POST", "/suppressions", params)

    @classmethod
    def list(cls, params=None):
        """The suppression list, newest first. Filters ``origin``, ``search``,
        ``created_after`` / ``created_before``; paging ``limit`` / ``after`` /
        ``before``. GET /suppressions"""
        qs = pick_query(
            params,
            ("limit", "after", "before", "origin", "search", "created_after", "created_before"),
        )
        return http_client.request("GET", f"/suppressions{qs}")

    @classmethod
    def get(cls, id_or_email):
        """One suppression, by id or by address (the account-wide row first).
        GET /suppressions/:id_or_email"""
        return http_client.request("GET", f"/suppressions/{_e(id_or_email)}")

    @classmethod
    def remove(cls, id_or_email):
        """Remove a suppression; by address removes every row for it.
        Returns ``{"object": "suppression", "id", "email", "deleted": True}``.
        DELETE /suppressions/:id_or_email"""
        return http_client.request("DELETE", f"/suppressions/{_e(id_or_email)}")

    @classmethod
    def batch_add(cls, params):
        """Suppress up to 1,000 addresses (``{"emails": [...]}``). Returns
        ``{"object": "list", "data": [suppression], "skipped": [{"email",
        "reason": 'invalid' | 'duplicate' | 'already_listed'}]}``.
        POST /suppressions/batch/add"""
        return http_client.request("POST", "/suppressions/batch/add", params)

    @classmethod
    def batch_remove(cls, params):
        """Remove up to 1,000 suppressions by ``ids`` and/or ``emails``.
        Returns ``{"object": "list", "data": [removed suppression]}``.
        POST /suppressions/batch/remove"""
        return http_client.request("POST", "/suppressions/batch/remove", params)
