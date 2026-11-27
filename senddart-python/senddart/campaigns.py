"""Campaigns resource — bulk sends to a domain's contact pool (DOMAIN-FIRST:
``domain`` is required on create and picks the contact pool the campaign
targets; ``from`` may be a different verified domain)."""

from typing import Any, Dict, List, TypedDict, Union

from . import http_client
from .http_client import paginate, path_escape as _e, pick_query

CreateParams = TypedDict(
    "CreateParams",
    {
        "domain": str,  # REQUIRED: the sending domain whose contact pool to target
        "from": str,  # required
        "subject": str,  # required
        "html": str,
        "text": str,
        "reply_to": Union[str, List[str]],
        "preview_text": str,
        "name": str,
        "segment_id": str,  # target a segment instead of everyone
        "topic_id": str,  # gate recipients by a topic subscription
        "recurrence": str,  # 'daily' | 'weekly' | 'monthly'
        "recurrence_every": int,  # periods between recurring sends (1-365)
        "ab_test": Dict[str, Any],  # A/B-test configuration
        "followups": List[Dict[str, Any]],  # engagement follow-ups (max 5)
        "list_to": bool,
        "unsubscribe_policy": str,  # 'account' | 'domain' | 'ignore'
        "send": bool,  # send immediately on create
        "scheduled_at": str,
        "schedule_timezone": str,  # IANA zone the schedule + daily batching run in
        "daily_batch_size": int,  # max recipients per batch-day (1-100000)
    },
    total=False,
)

UpdateParams = TypedDict(
    "UpdateParams",
    {
        "name": str,
        "from": str,
        "subject": str,
        "html": str,
        "text": str,
        "reply_to": Union[str, List[str]],
        "preview_text": str,
        "domain": str,  # re-point at another domain's pool (draft campaigns only)
        "segment_id": Union[str, None],
        "topic_id": Union[str, None],
        "recurrence": str,
        "recurrence_every": int,
        "ab_test": Dict[str, Any],
        "followups": List[Dict[str, Any]],  # replace pending follow-ups (max 5; [] clears)
        "list_to": bool,  # enable (True) or clear (False) the mailing-list To address
        "unsubscribe_policy": str,  # 'account' | 'domain' | 'ignore'
        "schedule_timezone": Union[str, None],  # IANA zone (None clears to account tz)
        "daily_batch_size": Union[int, None],  # 1-100000 (None clears)
    },
    total=False,
)


class SendParams(TypedDict, total=False):
    # Schedule instead of sending now: ISO 8601 or a phrase like 'in 1 min', at
    # most 30 days ahead. A time at or before now is a 422 validation_error.
    scheduled_at: str
    schedule_timezone: str  # IANA zone the schedule + daily batching run in; saved on the campaign
    # A manual batch: only the next N recipients not attempted yet (1-100000).
    # Works on a draft and again on a sent campaign; a recipient is never
    # selected twice. One-time campaigns without A/B testing only.
    recipient_limit: int


class TestParams(TypedDict):
    # 1-5 addresses; a comma-separated string is accepted too.
    to: Union[str, List[str]]


class RemoveBouncedContactsParams(TypedDict):
    version: str  # the 64-hex `version` from bounced_contacts()


class FollowupParams(TypedDict, total=False):
    condition: str  # required: 'delivered' | 'opened' | 'clicked' | 'replied'
    delay_days: int  # required: 0-7
    delay_hours: int  # required: 0-23
    html: str  # required: the follow-up body
    subject: str  # omit or "" to reuse the campaign's subject
    auto_followup: bool


class FollowupUpdateParams(FollowupParams, total=False):
    # Also send the edited follow-up to recipients it already went to.
    resend_previously_sent: bool


class RecipientListParams(TypedDict, total=False):
    # 'delivered' | 'opened' | 'clicked' | 'bounced' | 'complained' | 'failed' | 'suppressed'
    type: str
    limit: int  # 1-100 (default 20)
    after: str  # the `id` of the last recipient of the previous page


class ClickedLinksParams(TypedDict, total=False):
    limit: int  # 1-100 (default 50)


class Campaigns:
    """``senddart.Campaigns`` — the /campaigns endpoints."""

    CreateParams = CreateParams
    UpdateParams = UpdateParams
    SendParams = SendParams
    TestParams = TestParams
    RemoveBouncedContactsParams = RemoveBouncedContactsParams
    FollowupParams = FollowupParams
    FollowupUpdateParams = FollowupUpdateParams
    RecipientListParams = RecipientListParams
    ClickedLinksParams = ClickedLinksParams

    @classmethod
    def create(cls, params, options=None):
        """Create a campaign (``domain`` is required). POST /campaigns

        ``options={"idempotency_key": ...}`` makes a repeat with the same key
        and body return the first answer instead of a second campaign — and,
        with ``send: True``, a second send to the whole audience."""
        return http_client.request("POST", "/campaigns", params, options)

    @classmethod
    def get(cls, campaign_id):
        """Retrieve a campaign (rows carry ``updated_at``), with ``statistics``
        and ``followups``. Each follow-up carries ``mode``: ``"legacy"`` for
        one created inline through the ``followups`` list of :meth:`create` /
        :meth:`update` — NOT addressable by :meth:`get_followup`,
        :meth:`update_followup` or :meth:`remove_followup` (they answer 404) —
        or ``"manual"`` / ``"auto"`` for one made by :meth:`create_followup`.
        GET /campaigns/:id"""
        return http_client.request("GET", f"/campaigns/{_e(campaign_id)}")

    @classmethod
    def list(cls, params=None):
        """List campaigns (rows carry ``updated_at``). GET /campaigns"""
        return http_client.request("GET", f"/campaigns{paginate(params)}")

    @classmethod
    def update(cls, campaign_id, params):
        """Update a campaign. A ``{"name"}``-only rename is allowed in any
        status; every other field can only change while the campaign is a
        draft. PATCH /campaigns/:id"""
        return http_client.request("PATCH", f"/campaigns/{_e(campaign_id)}", params)

    @classmethod
    def send(cls, campaign_id, params=None, options=None):
        """Send now, or schedule with ``{"scheduled_at": ...}`` — which must be
        in the future (a time at or before now is a 422 ``validation_error``).
        An optional ``"schedule_timezone"`` (IANA name) is persisted onto the
        campaign so daily batching evaluates batch-days in that zone.

        ``"recipient_limit": N`` sends a manual batch instead: only the next N
        recipients not attempted yet. Call it again once the campaign is back
        to ``sent`` for the next batch; :meth:`batches` shows what is left.

        Returns ``{"id", "status" ("queued" | "scheduled"), "scheduled_at",
        "recipients"}``, plus ``"batch_id"`` and ``"selected_count"`` for a
        manual batch. Only ``id`` is guaranteed — read the rest with ``.get``.

        ``options={"idempotency_key": ...}`` makes a repeat with the same key
        and body return the first answer instead of a second send — so a
        retried ``recipient_limit`` call cannot send the NEXT batch. Without a
        key, read :meth:`batches` after a timeout before calling again.
        POST /campaigns/:id/send"""
        return http_client.request(
            "POST", f"/campaigns/{_e(campaign_id)}/send", params if params is not None else {}, options
        )

    @classmethod
    def cancel(cls, campaign_id):
        """Cancel a scheduled campaign (returns it to draft).
        POST /campaigns/:id/cancel"""
        return http_client.request("POST", f"/campaigns/{_e(campaign_id)}/cancel")

    @classmethod
    def stats(cls, campaign_id):
        """Per-campaign analytics (counts, engagement rates, top links).
        GET /campaigns/:id/stats"""
        return http_client.request("GET", f"/campaigns/{_e(campaign_id)}/stats")

    @classmethod
    def engagement(cls, campaign_id):
        """Who opened, clicked and replied — per-recipient engagement rows.
        Each of the three lists is capped at 500 rows and this endpoint is not
        paginated. GET /campaigns/:id/engagement"""
        return http_client.request("GET", f"/campaigns/{_e(campaign_id)}/engagement")

    @classmethod
    def ab(cls, campaign_id):
        """A/B winner evaluation for an A/B campaign (422 when the campaign is
        not an A/B test). Note the camelCase ``zScore`` / ``pValue`` keys in the
        result. GET /campaigns/:id/ab"""
        return http_client.request("GET", f"/campaigns/{_e(campaign_id)}/ab")

    @classmethod
    def remove(cls, campaign_id):
        """Delete a campaign. DELETE /campaigns/:id"""
        return http_client.request("DELETE", f"/campaigns/{_e(campaign_id)}")

    @classmethod
    def duplicate(cls, campaign_id):
        """Copy a campaign (any status) into a new DRAFT, follow-up rules
        included. Returns ``{"object": "campaign", "id", "name"}``.
        POST /campaigns/:id/duplicate"""
        return http_client.request("POST", f"/campaigns/{_e(campaign_id)}/duplicate")

    @classmethod
    def test(cls, campaign_id, params, options=None):
        """Send a test copy to 1-5 addresses (``{"to": str | [str]}``). The
        subject is prefixed ``[Test] ``, merge tags render sample/fallback
        values and the campaign's status is unchanged. Needs the send scope.
        ``options={"idempotency_key": ...}`` makes a repeat return the first
        answer. Returns ``{"object": "email", "id", "to": [str]}``.
        POST /campaigns/:id/test"""
        return http_client.request("POST", f"/campaigns/{_e(campaign_id)}/test", params, options)

    @classmethod
    def save_as_template(cls, campaign_id):
        """Save the campaign's content as a new DRAFT template (422
        ``validation_error`` when it has no content). Returns
        ``{"object": "template", "id", "name"}``. POST /campaigns/:id/template"""
        return http_client.request("POST", f"/campaigns/{_e(campaign_id)}/template")

    @classmethod
    def continue_sending(cls, campaign_id, options=None):
        """Resume a campaign the server ``paused`` (reputation or limit pause)
        once its checks pass. Needs the send scope. Returns ``{"id", "status":
        "queued", "remaining"}``; a campaign that is not paused, changed, or has
        nothing left is a 409 ``validation_error``, and quota/plan/reputation
        gates raise their usual names. ``options={"idempotency_key": ...}``
        makes a repeat with the same key return the first answer instead of
        resuming twice. POST /campaigns/:id/continue"""
        return http_client.request("POST", f"/campaigns/{_e(campaign_id)}/continue", None, options)

    @classmethod
    def bounced_contacts(cls, campaign_id):
        """Preview the campaign's bounced contacts: ``{"count", "sample"
        (up to 25 emails), "version"}``. Pass ``version`` to
        :meth:`remove_bounced_contacts`. GET /campaigns/:id/bounced-contacts"""
        return http_client.request("GET", f"/campaigns/{_e(campaign_id)}/bounced-contacts")

    @classmethod
    def remove_bounced_contacts(cls, campaign_id, params):
        """Remove the bounced contacts previewed by :meth:`bounced_contacts`
        — ``{"version"}``. Returns ``{"removed"}``. A 409 ``validation_error``
        means the list changed since the preview: fetch it again.
        POST /campaigns/:id/bounced-contacts"""
        return http_client.request(
            "POST", f"/campaigns/{_e(campaign_id)}/bounced-contacts", params
        )

    @classmethod
    def batches(cls, campaign_id):
        """Daily-batch progress: ``{"remaining_count", "current_batch_id",
        "can_send", "history_complete", "in_progress", "data": [{"id",
        "requested_count", "selected_count", "created_at", "attempted_count",
        "sent_count", "failed_count"}]}`` — newest first, at most 100, and
        not a paginated list. GET /campaigns/:id/batches"""
        return http_client.request("GET", f"/campaigns/{_e(campaign_id)}/batches")

    @classmethod
    def create_followup(cls, campaign_id, params, options=None):
        """Add a follow-up to a ``sending``/``sent`` campaign (at most 5
        active). ``condition``, ``delay_days``, ``delay_hours`` and ``html``
        are required. Needs the write and send scopes. Returns
        ``{"object": "campaign_followup", "id", "recipients"}``.
        ``options={"idempotency_key": ...}`` makes a repeat with the same key
        and body return the first answer instead of a second follow-up to the
        same people.

        This is a different kind of follow-up from the ``followups`` list of
        :meth:`create` / :meth:`update`: those inline ones (``mode: "legacy"``
        in :meth:`get`) are NOT addressable by :meth:`get_followup`,
        :meth:`update_followup` or :meth:`remove_followup` — those answer 404
        ``not_found`` for them. Change inline follow-ups with
        ``update(campaign_id, {"followups": [...]})`` while it is a draft.
        POST /campaigns/:id/followups"""
        return http_client.request(
            "POST", f"/campaigns/{_e(campaign_id)}/followups", params, options
        )

    @classmethod
    def get_followup(cls, campaign_id, followup_id):
        """Retrieve a follow-up: ``condition``, ``delay``, ``delay_days``,
        ``delay_hours``, ``subject``, ``html``, ``status``, ``run_at``,
        ``sent_count``, ``mode`` ('manual' | 'auto'), ``auto_followup``,
        ``content_version``, ``active`` and ``delivery_counts`` (``pending``,
        ``sending``, ``sent``, ``failed``, ``canceled``). Only follow-ups made
        by :meth:`create_followup`; an inline (``mode: "legacy"``) one is a 404
        ``not_found``.
        GET /campaigns/:id/followups/:followup_id"""
        return http_client.request(
            "GET", f"/campaigns/{_e(campaign_id)}/followups/{_e(followup_id)}"
        )

    @classmethod
    def update_followup(cls, campaign_id, followup_id, params):
        """Replace a follow-up. Send the FULL body again (it is validated like
        :meth:`create_followup`), plus ``resend_previously_sent`` to also send
        the edit to recipients it already reached. Returns
        ``{"object": "campaign_followup", "id", "recipients"}``. Only
        follow-ups made by :meth:`create_followup`; an inline
        (``mode: "legacy"``) one is a 404 ``not_found``.
        PATCH /campaigns/:id/followups/:followup_id"""
        return http_client.request(
            "PATCH", f"/campaigns/{_e(campaign_id)}/followups/{_e(followup_id)}", params
        )

    @classmethod
    def remove_followup(cls, campaign_id, followup_id):
        """Cancel a follow-up (not a hard delete). Returns
        ``{"object": "campaign_followup", "id", "canceled": True}``. Only
        follow-ups made by :meth:`create_followup`; an inline
        (``mode: "legacy"``) one is a 404 ``not_found``.
        DELETE /campaigns/:id/followups/:followup_id"""
        return http_client.request(
            "DELETE", f"/campaigns/{_e(campaign_id)}/followups/{_e(followup_id)}"
        )

    @classmethod
    def retry_followup(cls, campaign_id, followup_id):
        """Send a ``failed`` follow-up again, once its ``failure_reason`` is
        fixed, to the recipients it has not reached (nobody gets it twice).
        Works for inline and managed follow-ups; write + send scope. Returns
        ``{"object": "campaign_followup", "id", "status"}`` (``scheduled``, or
        ``active`` for an automatic one). A 409 ``validation_error`` when it
        is not failed, nothing is left, or the campaign can no longer send
        follow-ups; 422 when the From domain is not verified or it needs opens
        with open tracking off. Takes no idempotency key: after a timeout,
        check :meth:`get` before calling again.
        POST /campaigns/:id/followups/:followup_id/retry"""
        return http_client.request(
            "POST", f"/campaigns/{_e(campaign_id)}/followups/{_e(followup_id)}/retry"
        )

    @classmethod
    def recipients(cls, campaign_id, params=None):
        """One page of the people the campaign went to, optionally only one
        outcome (``type``). Rows: ``{"object": "campaign_recipient", "id",
        "email", "contact_id", "status", "sent_at", "opened_at", "clicked_at",
        "open_count", "click_count"}``; page on with ``after`` = the last
        row's ``id``. Marketing analytics: paid marketing plans only.
        GET /campaigns/:id/recipients"""
        qs = pick_query(params, ("type", "limit", "after"))
        return http_client.request("GET", f"/campaigns/{_e(campaign_id)}/recipients{qs}")

    @classmethod
    def clicked_links(cls, campaign_id, params=None):
        """Every tracked link with its click total, most-clicked first:
        ``{"object": "list", "data": [{"object": "campaign_link", "url",
        "clicks"}]}`` (``limit`` 1-100, default 50). Marketing analytics: paid
        marketing plans only. GET /campaigns/:id/clicked-links"""
        qs = pick_query(params, ("limit",))
        return http_client.request("GET", f"/campaigns/{_e(campaign_id)}/clicked-links{qs}")
