"""Reputation resource — what the account and each sending domain may send
right now, why, and what raises it."""

from typing import List, Optional, TypedDict

from . import http_client

# Every enum-like field below is a plain ``str``: a value newer than this SDK
# version reads through unchanged. The known values are listed beside each one.


class CapacityWindow(TypedDict):
    limit: Optional[int]  # None = no limit
    used: int
    remaining: Optional[int]  # None when there is no limit
    resets_at: Optional[str]  # ISO 8601


class StageRequirement(TypedDict):
    days_since_first_send: int
    accepted_emails: int


class NextStage(TypedDict):
    stage: int
    hourly_limit: int
    daily_limit: int
    requires: StageRequirement  # what the next stage needs
    progress: StageRequirement  # where the sender is now


class _SendingCapacityScopeBase(TypedDict):
    scope: str  # "account" | "domain"
    status: str  # healthy | watch | throttled | paused | blocked
    label: str
    summary: str
    reason: Optional[str]  # see REASONS
    cause: Optional[str]  # complaints | bounces | review
    stage: int
    max_stage: int
    sending: bool
    hourly: CapacityWindow
    daily: CapacityWindow
    next_stage: Optional[NextStage]
    lifted_by: Optional[str]  # next_stage | window | recovery | review | retry
    lifts_when: Optional[str]
    first_send_at: Optional[str]  # ISO 8601


class SendingCapacityScope(_SendingCapacityScopeBase, total=False):
    # Present only when scope is "domain".
    domain_id: str
    domain_name: str
    domain_key: str


class SendingCapacity(TypedDict):
    object: str  # "sending_capacity"
    account: SendingCapacityScope
    domains: List[SendingCapacityScope]
    support_email: str


class ReputationDetail(TypedDict, total=False):
    """The ``reputation`` object of a ``reputation_paused`` /
    ``reputation_limit_exceeded`` error (:attr:`senddart.SendDartError.reputation`).
    Every key is optional; read with ``.get``."""

    retryable: bool
    scope: str  # tenant | domain | platform
    status: str
    scope_key: str
    hourly_limit: Optional[int]
    daily_limit: Optional[int]
    hourly_used: int
    daily_used: int
    retry_at: Optional[str]  # ISO 8601
    support_email: str
    # 1.3.0
    reason: str  # see REASONS
    cause: Optional[str]  # complaints | bounces | review
    stage: int
    max_stage: int
    requested: int  # recipients the refused request asked for
    limit_window: str  # hourly | daily — the window that ran out
    next_stage: Optional[NextStage]
    lifted_by: str  # next_stage | window | recovery | review | retry
    lifts_when: str


# Known values of the string fields above (not exhaustive: newer servers may
# answer others).
STATUSES = ("healthy", "watch", "throttled", "paused", "blocked")
CAUSES = ("complaints", "bounces", "review")
LIFTED_BY = ("next_stage", "window", "recovery", "review", "retry")
REASONS = (
    "warming_up", "top_stage", "complaint_throttle", "bounce_throttle",
    "review_throttle", "paused", "blocked", "platform_safety",
    "domain_unavailable", "duplicate_send",
)


class Reputation:
    """``senddart.Reputation`` — the /reputation endpoint (any key that can read)."""

    SendingCapacity = SendingCapacity
    SendingCapacityScope = SendingCapacityScope
    CapacityWindow = CapacityWindow
    NextStage = NextStage
    ReputationDetail = ReputationDetail
    STATUSES = STATUSES
    CAUSES = CAUSES
    LIFTED_BY = LIFTED_BY
    REASONS = REASONS

    @classmethod
    def get(cls) -> SendingCapacity:
        """The sending limits the send gate applies right now:
        ``{"object": "sending_capacity", "account": {...}, "domains": [{...}],
        "support_email"}``. Each scope carries ``scope`` (``"account"`` |
        ``"domain"``; a domain adds ``domain_id``, ``domain_name``,
        ``domain_key``), ``status``, ``label``, ``summary``, ``reason``,
        ``cause``, ``stage`` / ``max_stage``, ``sending``, the ``hourly`` and
        ``daily`` windows (``{"limit", "used", "remaining", "resets_at"}``, a
        ``limit`` of ``None`` = no limit), ``next_stage`` (or ``None``),
        ``lifted_by``, ``lifts_when`` and ``first_send_at``. The same words as
        a refused send's :attr:`senddart.SendDartError.reputation`.
        GET /reputation"""
        return http_client.request("GET", "/reputation")
