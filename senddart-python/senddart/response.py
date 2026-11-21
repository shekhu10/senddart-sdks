"""Response metadata — status code, headers and rate-limit state.

Every SDK method still returns the parsed JSON body. The HTTP status and
headers of the most recent response are kept alongside, per thread, and read
with :func:`senddart.last_response`; a raised :class:`senddart.SendDartError`
carries the same headers on ``e.headers`` / ``e.rate_limit``.
"""

import threading
from typing import Any, Dict, NamedTuple, Optional

_local = threading.local()


def _normalize_headers(headers: Any) -> Dict[str, str]:
    """Copy response headers into a plain dict with lower-cased names.

    Accepts an ``http.client.HTTPMessage`` or any mapping. A header sent more
    than once is joined with ``", "``. Never raises: this runs while an error
    for a failed response is being built, and an exception here would replace
    the API's error envelope."""
    out: Dict[str, str] = {}
    if not headers:
        return out
    try:
        for name, value in headers.items():
            key = str(name).lower()
            text = str(value)
            out[key] = f"{out[key]}, {text}" if key in out else text
    except Exception:  # noqa: BLE001 — headers are a hint, never a failure
        return out
    return out


def _int_header(headers: Dict[str, str], name: str) -> Optional[int]:
    value = headers.get(name)
    if value is None:
        return None
    try:
        number = int(str(value).strip())
    except (TypeError, ValueError):
        return None
    return number if number >= 0 else None


class RateLimit(NamedTuple):
    """The rate-limit window advertised by a response.

    Each field is ``None`` when the header was absent or unreadable.

    * ``limit`` — ``RateLimit-Limit``: requests allowed in the current window.
    * ``remaining`` — ``RateLimit-Remaining``: requests left in the window.
    * ``reset`` — ``RateLimit-Reset``: seconds until the window resets.
    * ``retry_after`` — ``Retry-After`` in seconds (set on a 429), uncapped.
    """

    limit: Optional[int]
    remaining: Optional[int]
    reset: Optional[int]
    retry_after: Optional[float]

    @classmethod
    def from_headers(cls, headers: Any) -> "RateLimit":
        """Read the rate-limit headers from a header mapping (any case)."""
        from .http_client import _parse_retry_after  # late: avoids an import cycle

        normalized = _normalize_headers(headers)
        return cls(
            limit=_int_header(normalized, "ratelimit-limit"),
            remaining=_int_header(normalized, "ratelimit-remaining"),
            reset=_int_header(normalized, "ratelimit-reset"),
            retry_after=_parse_retry_after(normalized.get("retry-after")),
        )


class ResponseInfo:
    """Status code and headers of one HTTP response.

    ``headers`` is a plain dict with lower-cased names (``"ratelimit-remaining"``,
    ``"retry-after"``, ...). Use :meth:`header` for a case-insensitive lookup
    and :attr:`rate_limit` for the parsed rate-limit window."""

    __slots__ = ("status_code", "headers")

    def __init__(self, status_code: int, headers: Any = None):
        self.status_code = status_code
        self.headers = _normalize_headers(headers)

    def header(self, name: str) -> Optional[str]:
        """One header's value by name, case-insensitively; ``None`` if absent."""
        return self.headers.get(name.lower())

    @property
    def rate_limit(self) -> RateLimit:
        """The parsed ``RateLimit-*`` / ``Retry-After`` headers."""
        return RateLimit.from_headers(self.headers)

    def __repr__(self) -> str:
        return f"ResponseInfo(status_code={self.status_code!r}, headers={self.headers!r})"


def last_response() -> Optional[ResponseInfo]:
    """The status and headers of the most recent API response on THIS thread.

    Set by every SDK call — successful or not — and ``None`` before the first
    call, or when the last call got no HTTP response at all (network error,
    timeout, missing API key). It is thread-local, so concurrent threads each
    see their own last call; read it straight after the call it describes::

        senddart.Emails.send(params)
        info = senddart.last_response()
        if info and info.rate_limit.remaining == 0:
            time.sleep(info.rate_limit.reset or 1)
    """
    return getattr(_local, "value", None)


def _record(status_code: int, headers: Any) -> None:
    _local.value = ResponseInfo(status_code, headers)


def _reset() -> None:
    _local.value = None
