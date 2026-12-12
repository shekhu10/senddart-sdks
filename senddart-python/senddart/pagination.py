"""Auto-pagination over the cursor-paginated ``list`` endpoints."""

from typing import Any, Callable, Dict, Iterator, Optional

import senddart

from .exceptions import SendDartError
from .locales import sdk_message

DEFAULT_PAGE_SIZE = 100


def auto_paginate(
    list_method: Callable[[Dict[str, Any]], Any],
    params: Optional[Dict[str, Any]] = None,
) -> Iterator[Any]:
    """Yield every item of a paginated list, fetching pages as you go.

    ``list_method`` is any SDK list call that takes a params dict and answers
    ``{"object": "list", "has_more", "data"}``; ``params`` are passed through
    (filters, ``domain``, ``audience_id``, ...). Pages are requested with
    ``limit=100`` unless you set ``limit``, and each next page uses
    ``after=<last item id>`` (its ``email_id`` on lists keyed that way, such as
    ``senddart.Polls.list``) until ``has_more`` is false. Start part-way with
    your own ``after``; ``before`` (backwards paging) is not supported here.

    Lazy: nothing is requested until you iterate, and breaking out of the loop
    stops further requests. Errors raise :class:`senddart.SendDartError` from
    the page that failed; a page that says ``has_more`` but whose last row has
    neither ``id`` nor ``email_id`` raises one too (status 0,
    ``pagination_error``) rather than end early and pass for a complete list::

        for campaign in senddart.auto_paginate(senddart.Campaigns.list):
            print(campaign["id"])

        # For lists that also take an id, wrap the call:
        runs = senddart.auto_paginate(
            lambda p: senddart.Automations.runs(automation_id, p), {"status": "failed"}
        )
    """
    query = dict(params or {})
    if query.get("before") is not None:
        raise ValueError(sdk_message(senddart.locale, "pagination.forward", "auto_paginate pages forward with `after`; remove `before`."))
    query.pop("before", None)
    if query.get("limit") is None:
        query["limit"] = DEFAULT_PAGE_SIZE
    return _pages(list_method, query)


def _cursor(row):
    """The cursor a row offers: its ``id``, or its ``email_id`` on lists keyed
    that way (``senddart.Polls.list``). ``None`` when it offers neither."""
    if not isinstance(row, dict):
        return None
    for key in ("id", "email_id"):
        value = row.get(key)
        if isinstance(value, (str, int)) and not isinstance(value, bool) and str(value) != "":
            return str(value)
    return None


def _pages(list_method, query):
    while True:
        page = list_method(dict(query))
        data = page.get("data") if isinstance(page, dict) else None
        if not isinstance(data, list):
            return
        for item in data:
            yield item
        if not page.get("has_more"):
            return
        cursor = _cursor(data[-1]) if data else None
        if cursor is None:
            # Stopping here would pass a partial list off as the whole one.
            raise SendDartError(
                0,
                "pagination_error",
                sdk_message(senddart.locale, "pagination.cursor",
                            "auto_paginate: the list reports has_more but its last row has no "
                            "`id` or `email_id` to page from."),
            )
        if cursor == query.get("after"):
            # The same cursor again: stop rather than refetch the page forever.
            return
        query["after"] = cursor
