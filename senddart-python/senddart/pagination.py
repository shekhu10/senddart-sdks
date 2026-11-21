"""Auto-pagination over the cursor-paginated ``list`` endpoints."""

from typing import Any, Callable, Dict, Iterator, Optional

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
    ``after=<last item id>`` until ``has_more`` is false. Start part-way with
    your own ``after``; ``before`` (backwards paging) is not supported here.

    Lazy: nothing is requested until you iterate, and breaking out of the loop
    stops further requests. Errors raise :class:`senddart.SendDartError` from
    the page that failed::

        for campaign in senddart.auto_paginate(senddart.Campaigns.list):
            print(campaign["id"])

        # For lists that also take an id, wrap the call:
        runs = senddart.auto_paginate(
            lambda p: senddart.Automations.runs(automation_id, p), {"status": "failed"}
        )
    """
    query = dict(params or {})
    if query.get("before") is not None:
        raise ValueError("auto_paginate pages forward with `after`; remove `before`.")
    query.pop("before", None)
    if query.get("limit") is None:
        query["limit"] = DEFAULT_PAGE_SIZE
    return _pages(list_method, query)


def _pages(list_method, query):
    while True:
        page = list_method(dict(query))
        data = page.get("data") if isinstance(page, dict) else None
        if not isinstance(data, list):
            return
        for item in data:
            yield item
        if not page.get("has_more") or not data:
            return
        last = data[-1]
        cursor = last.get("id") if isinstance(last, dict) else None
        if not cursor or cursor == query.get("after"):
            # No usable cursor: stop rather than refetch the same page forever.
            return
        query["after"] = cursor
