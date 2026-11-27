"""Exceptions raised by the SendDart SDK."""

from .response import RateLimit, _normalize_headers


class SendDartError(Exception):
    """An API (or transport) error.

    Carries the ``{statusCode, name, message}`` body returned by the
    SendDart API on non-2xx responses. ``status_code`` is 0 for
    transport-level failures (``name`` = ``network_error``) and for
    client-side errors raised before any request: ``missing_api_key``,
    ``validation_error`` (an empty, ``.`` or ``..`` id in a request path) and
    ``pagination_error`` (:func:`senddart.auto_paginate` given ``has_more``
    with no cursor to follow).

    Match on :attr:`name`, never on :attr:`message` — messages are scrubbed of
    provider identifiers server-side and are not a stable contract. Some
    handlers also override the status a ``name`` normally maps to, so read
    :attr:`status_code` rather than assuming one from the name.

    Errors can carry extra data alongside the three envelope fields; the whole
    parsed body is kept on :attr:`body`, with the common extras surfaced as:

    * :attr:`limit` — plan/quota rejections (``plan_limit_reached``,
      ``*_quota_exceeded``, ``contact_limit_reached``) describe the cap that
      was hit and the next plan up.
    * :attr:`reputation` — reputation gates (``reputation_paused``,
      ``reputation_limit_exceeded``).
    * :attr:`sent` / :attr:`sent_count` — a ``POST /emails/batch`` that failed
      part way through, naming the emails that DID go out.
    * :attr:`errors` / :attr:`failed_index` — the batch emails left out because
      they could not be mailed (``{"index", "name", "message"}``), and the
      position of the email that stopped a partial batch.
    * :attr:`retry_after` — the ``Retry-After`` header in seconds, when set.
      The client waits out up to 30 seconds itself; a longer wait is not slept
      on — the error is raised at once with the value here, for you to
      schedule.
    * :attr:`contacts` / :attr:`runs_left` — 409
      ``insufficient_automation_runs`` from enabling a scheduled automation
      bigger than the runs left; repeat with ``allow_partial: True``.
    * :attr:`waiting` / :attr:`oldest` — 409 ``waiting_enrollments`` from
      enabling an automation whose contacts have waited over an hour; repeat
      the update with ``on_waiting`` (``"resume"`` or ``"skip_waiting"``).
    * :attr:`headers` / :attr:`rate_limit` — the response headers (lower-cased
      names) and the parsed ``RateLimit-*`` / ``Retry-After`` window; empty /
      all-``None`` when there was no HTTP response.
    """

    def __init__(
        self,
        status_code=0,
        name="application_error",
        message="",
        body=None,
        retry_after=None,
        headers=None,
    ):
        super().__init__(message or name)
        self.status_code = status_code
        self.name = name
        self.message = message
        self.body = body if isinstance(body, dict) else {}
        self.retry_after = retry_after
        self.headers = _normalize_headers(headers)

    @property
    def rate_limit(self):
        """The parsed rate-limit headers of the failed response, as a
        :class:`senddart.RateLimit` (fields ``None`` when absent)."""
        return RateLimit.from_headers(self.headers)

    @property
    def waiting(self):
        """How many contacts are waiting, on a 409 ``waiting_enrollments``
        (enabling an automation that was off); else ``None``. Not retryable —
        repeat the update with ``on_waiting``."""
        value = self.body.get("waiting")
        return value if isinstance(value, int) and not isinstance(value, bool) else None

    @property
    def oldest(self):
        """The oldest waiting contact's due time (ISO 8601) on a 409
        ``waiting_enrollments``; else ``None``."""
        value = self.body.get("oldest")
        return value if isinstance(value, str) else None

    @property
    def statusCode(self):  # noqa: N802 — mirrors the API error body key
        """Alias matching the API error body key ``statusCode``."""
        return self.status_code

    @property
    def id(self):
        """Original email for a failed or unconfirmed send; inspect before resending."""
        value = self.body.get("id")
        return value if isinstance(value, str) else None

    @property
    def reserved(self):
        """Reserved batch prefix, including unconfirmed provider handoffs."""
        value = self.body.get("reserved")
        return value if isinstance(value, list) else []

    @property
    def unsent_count(self):
        """Never-attempted tail, distinct from unconfirmed reserved emails."""
        value = self.body.get("unsent_count")
        return value if isinstance(value, int) and not isinstance(value, bool) else None

    @property
    def limit(self):
        """The ``limit`` object on plan/quota errors, else ``None``.

        A ``limit`` the API sends in a shape this version does not expect reads
        as ``None`` rather than being handed back raw, so ``e.limit["kind"]``
        never raises from inside a caller's error handler. The raw value is
        still on :attr:`body`."""
        value = self.body.get("limit")
        return value if isinstance(value, dict) else None

    @property
    def reputation(self):
        """The ``reputation`` object on reputation errors, else ``None``.

        Every key is optional (read with ``.get``): ``retryable``, ``scope``
        (``tenant`` | ``domain`` | ``platform``), ``status``, ``scope_key``,
        ``hourly_limit``, ``daily_limit``, ``hourly_used``, ``daily_used``,
        ``retry_at``, ``support_email`` and, from 1.3.0, ``reason`` (e.g.
        ``warming_up``, ``complaint_throttle``; see
        ``senddart.Reputation.REASONS``), ``cause`` (``complaints`` |
        ``bounces`` | ``review`` | ``None``), ``stage``, ``max_stage``,
        ``requested``, ``limit_window`` (``hourly`` | ``daily``),
        ``next_stage`` (the :meth:`senddart.Reputation.get` shape, or
        ``None``), ``lifted_by`` and ``lifts_when``. Enum-like values are
        plain strings, so a value newer than this SDK reads through. Typed as
        ``senddart.Reputation.ReputationDetail``.

        Same shape tolerance as :attr:`limit`."""
        value = self.body.get("reputation")
        return value if isinstance(value, dict) else None

    @property
    def sent(self):
        """Emails already sent before a batch failed part way through.

        ``[]`` on every other error — unlike :attr:`limit` and
        :attr:`reputation`, this is a list rather than ``None``, so it can be
        iterated unconditionally."""
        value = self.body.get("sent")
        return value if isinstance(value, list) else []

    @property
    def errors(self):
        """The emails of a batch that were left out because they could not be
        mailed, as ``[{"index", "name", "message"}]`` by position in the
        request. ``[]`` on every other error."""
        value = self.body.get("errors")
        return [e for e in value if isinstance(e, dict)] if isinstance(value, list) else []

    @property
    def contacts(self):
        """On a 409 ``insufficient_automation_runs``, how many contacts the
        scheduled automation would enrol; else ``None``."""
        value = self.body.get("contacts")
        return value if isinstance(value, int) and not isinstance(value, bool) else None

    @property
    def runs_left(self):
        """On a 409 ``insufficient_automation_runs``, the automation runs the
        plan has left; else ``None``. Repeat the update with
        ``allow_partial: True`` to enable the automation anyway."""
        value = self.body.get("runs_left")
        return value if isinstance(value, int) and not isinstance(value, bool) else None

    @property
    def failed_index(self):
        """On a batch that failed part way through, the position of the email
        that stopped it; else ``None``."""
        value = self.body.get("failed_index")
        return value if isinstance(value, int) and not isinstance(value, bool) else None

    @property
    def sent_count(self):
        """How many emails went out before a batch failed part way through.

        Falls back to ``len(sent)`` when the body carried the list but not the
        count, and is therefore ``0`` — not ``None`` — on every other error."""
        count = self.body.get("sent_count")
        if isinstance(count, int) and not isinstance(count, bool):
            return count
        return len(self.sent)

    def __str__(self):
        return f"[{self.name}] {self.message} (status {self.status_code})"
