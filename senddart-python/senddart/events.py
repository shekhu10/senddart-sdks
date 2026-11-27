"""Events resource — send custom events that trigger automations, plus
custom-event definitions. DOMAIN-FIRST: ``domain`` is REQUIRED on
``Events.send`` (only automations belonging to that domain are triggered)."""

from typing import Any, Dict, TypedDict, Union

from . import http_client
from .http_client import paginate, path_escape as _e


class SendParams(TypedDict, total=False):
    event: str  # the custom event name automations trigger on (`name` = alias)
    name: str  # alias for `event`
    domain: str  # REQUIRED: the sending domain this event belongs to
    contact_id: str  # identify the contact by id (contact_id OR email)
    email: str  # identify the contact by email (contact_id OR email)
    payload: Dict[str, Any]  # arbitrary event payload (`data` = alias)
    data: Dict[str, Any]  # alias for `payload`


class CreateParams(TypedDict, total=False):
    name: str  # required (cannot start with the reserved `senddart:` prefix)
    schema: Dict[str, str]  # flat key -> 'string' | 'number' | 'boolean' | 'date'


class UpdateParams(TypedDict, total=False):
    # The name is immutable (automations reference it) — sending `name` is a
    # 422. Only the payload schema can be changed; None clears it.
    schema: Union[Dict[str, str], None]


class Events:
    """``senddart.Events`` — the /events endpoints."""

    SendParams = SendParams
    CreateParams = CreateParams
    UpdateParams = UpdateParams

    @classmethod
    def send(cls, params, options=None):
        """Send a custom event that automations can trigger on (``domain`` is
        required). POST /events/send

        Returns ``{"object": "event", "id", "event", "contact_id", "enrolled",
        "run_limit_reached"}``. The event is always recorded; when the plan's
        automation-run limit kept the contact out of an automation,
        ``run_limit_reached`` is True (this is no longer a 429).

        ``options={"idempotency_key": ...}`` makes a repeat with the same key
        and body return the first answer instead of a SECOND event that could
        enroll the contact twice. Without a key, a retry records the event
        again."""
        return http_client.request("POST", "/events/send", params, options)

    @classmethod
    def create(cls, params, options=None):
        """Create a custom-event definition (name + optional payload schema).
        POST /events

        A body carrying ``contact_id``/``email`` is treated as an event INGEST
        instead (identical to :meth:`send`). ``options={"idempotency_key":
        ...}`` is forwarded but the server ignores it here (only :meth:`send`
        honours one)."""
        return http_client.request("POST", "/events", params, options)

    @classmethod
    def list(cls, params=None):
        """List custom-event definitions. GET /events"""
        return http_client.request("GET", f"/events{paginate(params)}")

    @classmethod
    def get(cls, event_id):
        """Retrieve one custom-event definition by its id OR its name:
        ``{"object": "event", "id", "name", "schema", "created_at",
        "updated_at"}``. GET /events/:id"""
        return http_client.request("GET", f"/events/{_e(event_id)}")

    @classmethod
    def update(cls, event_id, params):
        """Update a custom-event definition's payload schema. The event NAME is
        immutable — create a new event to rename. PATCH /events/:id"""
        return http_client.request("PATCH", f"/events/{_e(event_id)}", params)

    @classmethod
    def remove(cls, event_id):
        """Delete a custom-event definition. DELETE /events/:id"""
        return http_client.request("DELETE", f"/events/{_e(event_id)}")
