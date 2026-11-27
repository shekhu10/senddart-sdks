"""Inboxes resource — shared team inboxes: the inbox itself, its labels,
conversations (threads) and their emails, drafts, and the AI agent settings.

Every list answers ``{"object": "list", "has_more", "data"}``. Objects carry
``object`` = ``inbox`` | ``inbox_label`` | ``inbox_thread`` | ``inbox_email``
| ``inbox_draft`` | ``inbox_agent``. A refusal from the inbox rules is a 422
``validation_error`` (404 ``not_found``) whose body also has a machine
``code`` (e.g. ``receiving_choice_required``) — read it from
``SendDartError.body["code"]``.
"""

from typing import Any, Dict, List, TypedDict, Union

from . import http_client
from .http_client import paginate, path_escape as _e, pick_query

_THREAD_QUERY = (
    "folder", "label", "query", "from", "to", "start_date", "end_date", "unread",
    "limit", "after",
)


class CreateParams(TypedDict, total=False):
    email_address: str  # full address, e.g. support@yourdomain.com (its domain is looked up by name)
    local: str  # the part before @, with domain_id (instead of email_address)
    domain_id: str
    name: str
    from_name: str
    receiving: str  # 'domain' | 'forward' — only asked when the domain cannot receive yet


class UpdateParams(TypedDict, total=False):
    name: str
    from_name: str
    view_mode: str  # 'list' | 'board'


class LabelParams(TypedDict, total=False):
    name: str  # required on create
    color: str  # gray, red, orange, amber, green, teal, blue, violet, pink


# `from` is a Python keyword, so the thread query uses the functional syntax.
ThreadListParams = TypedDict(
    "ThreadListParams",
    {
        "folder": str,  # inbox (default) | sent | archive | spam | trash
        "label": str,  # a label id
        "query": str,  # dashboard search syntax: from: to: label: has:attachment is:unread after: before:
        "from": Union[str, List[str]],  # sender address(es), comma list
        "to": Union[str, List[str]],
        "start_date": str,  # YYYY-MM-DD
        "end_date": str,  # YYYY-MM-DD, exclusive
        "unread": bool,
        "limit": int,
        "after": str,  # last thread id of the previous page (no `before`: forward only)
    },
    total=False,
)


class ThreadUpdateParams(TypedDict, total=False):
    folder: str  # inbox | archive | spam | trash
    read: bool  # or `unread` — not both
    unread: bool
    assignee: Union[str, None]  # a teammate's address, or None to unassign


class ThreadLabelsParams(TypedDict):
    labels: List[str]  # label ids


class AnswerParams(TypedDict, total=False):
    to: Union[str, List[str]]  # required to forward; a reply goes to the sender unless given
    cc: Union[str, List[str]]
    bcc: Union[str, List[str]]
    subject: str
    html: str  # a reply needs html, text or attachments
    text: str
    reply_all: bool  # replies only
    attachments: List[Dict[str, Any]]  # POST /emails attachments (content or path), max 20


class DraftCreateParams(TypedDict, total=False):
    mode: str  # compose (default) | reply | reply_all | forward
    email_id: str  # the thread email being answered (every mode but compose)
    to: Union[str, List[str]]
    cc: Union[str, List[str]]
    bcc: Union[str, List[str]]
    subject: str
    html: str
    text: str
    attachments: List[Dict[str, Any]]  # {filename, content (base64), content_type?}


class DraftUpdateParams(TypedDict, total=False):
    to: Union[str, List[str]]
    cc: Union[str, List[str]]
    bcc: Union[str, List[str]]
    subject: str
    html: str
    text: str


class AgentTone(TypedDict, total=False):
    length: int  # 0-100
    register: int  # 0-100


class AgentUpdateParams(TypedDict, total=False):
    instructions: str
    actions: List[str]  # any of the agent's `available_actions`
    tone: AgentTone


class Inboxes:
    """``senddart.Inboxes`` — the /inboxes endpoints."""

    CreateParams = CreateParams
    UpdateParams = UpdateParams

    @classmethod
    def create(cls, params):
        """Create an inbox — ``{"email_address"}`` or ``{"local",
        "domain_id"}``, plus ``name``, ``from_name`` and ``receiving``.
        Returns the ``inbox`` (``id``, ``address``, ``name``, ``from_name``,
        ``view_mode``, ``domain_id``, ``domain``, ``receiving`` ('forward' |
        'ready' | 'pending' | 'off'), ``domain_status`` (the domain's status,
        e.g. 'verified' or 'revoked', or None when the workspace no longer has
        it), ``forward_address``, ``unread``, ``drafts``,
        ``last_received_at``, ``created_at``). POST /inboxes"""
        return http_client.request("POST", "/inboxes", params)

    @classmethod
    def list(cls, params=None):
        """List the workspace's inboxes (``limit`` / ``after`` / ``before``).
        GET /inboxes"""
        return http_client.request("GET", f"/inboxes{paginate(params)}")

    @classmethod
    def get(cls, inbox_id):
        """Retrieve an inbox. GET /inboxes/:id"""
        return http_client.request("GET", f"/inboxes/{_e(inbox_id)}")

    @classmethod
    def update(cls, inbox_id, params):
        """Update ``name``, ``from_name`` or ``view_mode``. PATCH /inboxes/:id"""
        return http_client.request("PATCH", f"/inboxes/{_e(inbox_id)}", params)

    @classmethod
    def import_mail(cls, inbox_id):
        """File mail sent to the inbox's address that is not in it yet —
        mail from before the inbox existed, and anything live filing missed —
        into its conversations. Each call files what fits in a few seconds and
        returns ``{"object": "inbox_import", "inbox_id", "imported", "more"}``;
        call again while ``more`` is True. Safe to repeat (mail already in the
        inbox is skipped). Needs a full-access key. (``import`` is a Python
        keyword, hence the name.) POST /inboxes/:id/import"""
        return http_client.request("POST", f"/inboxes/{_e(inbox_id)}/import")

    @classmethod
    def remove(cls, inbox_id):
        """Delete an inbox with its threads, labels and drafts (the messages
        stay under Emails). Returns ``{"object": "inbox", "id", "deleted":
        True}``. DELETE /inboxes/:id"""
        return http_client.request("DELETE", f"/inboxes/{_e(inbox_id)}")

    class Labels:
        """``senddart.Inboxes.Labels`` — an inbox's labels."""

        Params = LabelParams

        @classmethod
        def create(cls, inbox_id, params):
            """Create a label (``name``, ``color``). Returns ``{"object":
            "inbox_label", "id", "inbox_id", "name", "color", "threads"}``.
            POST /inboxes/:id/labels"""
            return http_client.request("POST", f"/inboxes/{_e(inbox_id)}/labels", params)

        @classmethod
        def list(cls, inbox_id, params=None):
            """Every label of the inbox with how many threads carry it.
            GET /inboxes/:id/labels"""
            return http_client.request("GET", f"/inboxes/{_e(inbox_id)}/labels{paginate(params)}")

        @classmethod
        def update(cls, inbox_id, label_id, params):
            """Rename or recolour a label. PATCH /inboxes/:id/labels/:label_id"""
            return http_client.request(
                "PATCH", f"/inboxes/{_e(inbox_id)}/labels/{_e(label_id)}", params
            )

        @classmethod
        def remove(cls, inbox_id, label_id):
            """Delete a label (it comes off every thread; the threads stay).
            DELETE /inboxes/:id/labels/:label_id"""
            return http_client.request("DELETE", f"/inboxes/{_e(inbox_id)}/labels/{_e(label_id)}")

    class Threads:
        """``senddart.Inboxes.Threads`` — conversations and their emails."""

        ListParams = ThreadListParams
        UpdateParams = ThreadUpdateParams
        LabelsParams = ThreadLabelsParams
        AnswerParams = AnswerParams

        @classmethod
        def list(cls, inbox_id, params=None):
            """One page of conversations, most recently active first. Filters:
            ``folder``, ``label``, ``query``, ``from``, ``to``, ``start_date``,
            ``end_date``, ``unread``; paging ``limit`` / ``after`` (``before``
            is a 422). GET /inboxes/:id/threads"""
            qs = pick_query(params, _THREAD_QUERY)
            return http_client.request("GET", f"/inboxes/{_e(inbox_id)}/threads{qs}")

        @classmethod
        def search(cls, inbox_id, params):
            """Search conversations — same filters and answer as :meth:`list`;
            looks across Inbox, Sent and Archive unless ``folder`` is spam or
            trash. GET /inboxes/:id/threads/search"""
            qs = pick_query(params, _THREAD_QUERY)
            return http_client.request("GET", f"/inboxes/{_e(inbox_id)}/threads/search{qs}")

        @classmethod
        def get(cls, inbox_id, thread_id):
            """Retrieve a conversation (``subject``, ``snippet``,
            ``participants``, ``folder``, ``unread``, ``assignee``,
            ``messages``, ``labels``...). GET /inboxes/:id/threads/:thread_id"""
            return http_client.request(
                "GET", f"/inboxes/{_e(inbox_id)}/threads/{_e(thread_id)}"
            )

        @classmethod
        def update(cls, inbox_id, thread_id, params):
            """Move (``folder``), mark ``read`` / ``unread`` or assign
            (``assignee``) a conversation. PATCH /inboxes/:id/threads/:thread_id"""
            return http_client.request(
                "PATCH", f"/inboxes/{_e(inbox_id)}/threads/{_e(thread_id)}", params
            )

        @classmethod
        def remove(cls, inbox_id, thread_id):
            """Move a conversation to Trash; one already in Trash is removed for
            good. Returns ``{"object": "inbox_thread", "id", "inbox_id",
            "deleted", "folder": "trash"}``. DELETE /inboxes/:id/threads/:thread_id"""
            return http_client.request(
                "DELETE", f"/inboxes/{_e(inbox_id)}/threads/{_e(thread_id)}"
            )

        @classmethod
        def add_labels(cls, inbox_id, thread_id, params):
            """Add labels (``{"labels": [label ids]}``); returns the thread.
            POST /inboxes/:id/threads/:thread_id/labels"""
            return http_client.request(
                "POST", f"/inboxes/{_e(inbox_id)}/threads/{_e(thread_id)}/labels", params
            )

        @classmethod
        def set_labels(cls, inbox_id, thread_id, params):
            """Make these the thread's only labels (``[]`` clears); returns the
            thread. PUT /inboxes/:id/threads/:thread_id/labels"""
            return http_client.request(
                "PUT", f"/inboxes/{_e(inbox_id)}/threads/{_e(thread_id)}/labels", params
            )

        @classmethod
        def remove_label(cls, inbox_id, thread_id, label_id):
            """Take one label off the thread; returns the thread.
            DELETE /inboxes/:id/threads/:thread_id/labels/:label_id"""
            return http_client.request(
                "DELETE",
                f"/inboxes/{_e(inbox_id)}/threads/{_e(thread_id)}/labels/{_e(label_id)}",
            )

        @classmethod
        def list_emails(cls, inbox_id, thread_id, params=None):
            """The conversation's messages, oldest first, as ``{"object":
            "list", "has_more", "data"}``. ``params``: ``limit`` (1-100,
            default 100) and ``after`` (the last email ``id`` of the previous
            page); call again while ``has_more`` is True.
            GET /inboxes/:id/threads/:thread_id/emails"""
            qs = pick_query(params, ("limit", "after"))
            return http_client.request(
                "GET", f"/inboxes/{_e(inbox_id)}/threads/{_e(thread_id)}/emails{qs}"
            )

        @classmethod
        def get_email(cls, inbox_id, thread_id, email_id):
            """One message of the conversation (``inbox_email``).
            GET /inboxes/:id/threads/:thread_id/emails/:email_id"""
            return http_client.request(
                "GET",
                f"/inboxes/{_e(inbox_id)}/threads/{_e(thread_id)}/emails/{_e(email_id)}",
            )

        @classmethod
        def reply(cls, inbox_id, thread_id, email_id, params, options=None):
            """Reply from the inbox address (to the sender, everyone with
            ``reply_all``, or ``to``). Needs a full-access key.
            ``options={"idempotency_key": ...}`` is honoured. Returns
            ``{"object": "email", "id", "inbox_id", "thread_id", "suppressed"}``
            — ``suppressed`` lists recipients left out because they are on the
            suppression list (``[]`` when none).
            POST /inboxes/:id/threads/:thread_id/emails/:email_id/reply"""
            return http_client.request(
                "POST",
                f"/inboxes/{_e(inbox_id)}/threads/{_e(thread_id)}/emails/{_e(email_id)}/reply",
                params,
                options,
            )

        @classmethod
        def forward(cls, inbox_id, thread_id, email_id, params, options=None):
            """Forward a message (``to`` required); the original is quoted and
            its files attached. Same answer and idempotency as :meth:`reply`,
            plus ``skipped_attachments`` naming any original file that could
            not be attached (only when there are some).
            POST /inboxes/:id/threads/:thread_id/emails/:email_id/forward"""
            return http_client.request(
                "POST",
                f"/inboxes/{_e(inbox_id)}/threads/{_e(thread_id)}/emails/{_e(email_id)}/forward",
                params,
                options,
            )

    class Drafts:
        """``senddart.Inboxes.Drafts`` — unsent messages."""

        CreateParams = DraftCreateParams
        UpdateParams = DraftUpdateParams

        @classmethod
        def create(cls, inbox_id, params=None):
            """Open a draft (``mode`` compose | reply | reply_all | forward;
            every mode but compose needs ``email_id``). A message has at most
            one open answer: asking again returns it. POST /inboxes/:id/drafts"""
            return http_client.request(
                "POST", f"/inboxes/{_e(inbox_id)}/drafts", params if params is not None else {}
            )

        @classmethod
        def list(cls, inbox_id, params=None):
            """The inbox's drafts, most recently edited first.
            GET /inboxes/:id/drafts"""
            return http_client.request("GET", f"/inboxes/{_e(inbox_id)}/drafts{paginate(params)}")

        @classmethod
        def get(cls, inbox_id, draft_id):
            """Retrieve a draft. GET /inboxes/:id/drafts/:draft_id"""
            return http_client.request("GET", f"/inboxes/{_e(inbox_id)}/drafts/{_e(draft_id)}")

        @classmethod
        def update(cls, inbox_id, draft_id, params):
            """Change ``to``, ``cc``, ``bcc``, ``subject``, ``html`` or
            ``text``. PATCH /inboxes/:id/drafts/:draft_id"""
            return http_client.request(
                "PATCH", f"/inboxes/{_e(inbox_id)}/drafts/{_e(draft_id)}", params
            )

        @classmethod
        def remove(cls, inbox_id, draft_id):
            """Discard a draft. DELETE /inboxes/:id/drafts/:draft_id"""
            return http_client.request("DELETE", f"/inboxes/{_e(inbox_id)}/drafts/{_e(draft_id)}")

        @classmethod
        def send(cls, inbox_id, draft_id, options=None):
            """Send the draft from the inbox address and file it in its
            conversation. Needs a full-access key; ``options={"idempotency_key":
            ...}`` is honoured. Returns ``{"object": "email", "id", "inbox_id",
            "thread_id", "suppressed"}``, plus ``skipped_attachments`` when a
            forward draft's original files could not all be attached.
            POST /inboxes/:id/drafts/:draft_id/send"""
            return http_client.request(
                "POST", f"/inboxes/{_e(inbox_id)}/drafts/{_e(draft_id)}/send", None, options
            )

    class Agent:
        """``senddart.Inboxes.Agent`` — the inbox's AI agent settings."""

        UpdateParams = AgentUpdateParams
        Tone = AgentTone

        @classmethod
        def get(cls, inbox_id):
            """``{"object": "inbox_agent", "inbox_id", "instructions",
            "actions", "tone": {"length", "register"}, "available_actions",
            "updated_at"}``. GET /inboxes/:id/agent"""
            return http_client.request("GET", f"/inboxes/{_e(inbox_id)}/agent")

        @classmethod
        def update(cls, inbox_id, params):
            """Change ``instructions``, ``actions`` or ``tone`` (``length`` /
            ``register``, 0-100). PATCH /inboxes/:id/agent"""
            return http_client.request("PATCH", f"/inboxes/{_e(inbox_id)}/agent", params)
