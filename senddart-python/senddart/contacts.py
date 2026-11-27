"""Contacts resource — DOMAIN-FIRST flat /contacts API plus the nested
/audiences/:id/contacts variants, bulk imports, segment membership and topics.

Domain-first model: each sending domain has its own contact POOL — the same
address on two domains is two records with separate consent. On the flat
``/contacts`` API, ``domain`` is REQUIRED to create/list and disambiguates an
EMAIL id on get/update/remove. Pass ``audience_id`` instead to target a
specific audience via the nested API.
"""

from typing import Dict, List, TypedDict, Union

from . import http_client
from .http_client import build_query, path_escape as _e, pick_query


class CreateParams(TypedDict, total=False):
    domain: str  # REQUIRED on the flat /contacts API (when audience_id is omitted)
    audience_id: str  # target a specific audience via the nested API instead
    email: str  # required
    first_name: str
    last_name: str
    unsubscribed: bool
    properties: Dict[str, Union[str, int, float]]


class UpdateParams(TypedDict, total=False):
    id: str  # required: contact id OR email
    domain: str  # disambiguates an EMAIL id across domains (flat API)
    audience_id: str  # omit for the flat /contacts/:id API
    first_name: str
    last_name: str
    unsubscribed: bool
    properties: Dict[str, Union[str, int, float]]


class ContactInput(TypedDict, total=False):
    email: str  # required
    first_name: str
    last_name: str
    unsubscribed: bool
    properties: Dict[str, Union[str, int, float]]


class UpdateTopicsParams(TypedDict):
    topics: List[Dict[str, str]]  # [{"id": ..., "subscription": "opt_in" | "opt_out"}]


class ImportCsvParams(TypedDict, total=False):
    audience_id: str  # required
    csv: str  # inline CSV text (max 5 MB, 10,000 rows) — or pass storage_key
    storage_key: str  # key from create_import_upload(), for files too big to inline
    file_name: str  # archived name for inline CSV; defaults to contacts.csv
    on_conflict: str  # 'upsert' (default) | 'skip'
    create_properties: bool  # False -> don't auto-register unseen columns
    segment_id: str  # add every imported email to this segment
    # {"<CSV header>": "email" | "first_name" | "last_name" | "unsubscribed" |
    # "ignore" | "<property key>"} — one column must be `email`, a field once.
    mapping: Dict[str, str]


class ImportUploadParams(TypedDict, total=False):
    audience_id: str  # required
    filename: str  # required, must end in .csv
    size: int  # required, bytes; max 256 MB


class PreviewImportParams(TypedDict, total=False):
    audience_id: str  # required
    storage_key: str  # required: from create_import_upload(), after the file was PUT
    mapping: Dict[str, str]  # same column mapping as import_csv


class Contacts:
    """``senddart.Contacts`` — the /contacts (+ nested audience) endpoints."""

    CreateParams = CreateParams
    UpdateParams = UpdateParams
    ContactInput = ContactInput
    UpdateTopicsParams = UpdateTopicsParams
    ImportCsvParams = ImportCsvParams
    ImportUploadParams = ImportUploadParams
    PreviewImportParams = PreviewImportParams

    @classmethod
    def create(cls, params):
        """Create a contact. Domain-first: pass ``domain`` to create in that
        domain's contact pool via the flat ``/contacts`` API (required there),
        or ``audience_id`` to target a specific audience via the nested API."""
        body = dict(params)
        audience_id = body.pop("audience_id", None)
        domain = body.pop("domain", None)
        if audience_id:
            # The nested audience route derives its pool from the path.
            return http_client.request("POST", f"/audiences/{_e(audience_id)}/contacts", body)
        if domain is not None:
            body["domain"] = domain
        return http_client.request("POST", "/contacts", body)

    @classmethod
    def get(cls, params):
        """Retrieve a contact by id or email — ``{"id", "domain"?, "audience_id"?}``.
        An id is exact; an EMAIL can exist in several domains' pools, so pass
        ``domain`` to pick the pool (omitted → the oldest match anywhere)."""
        cid = _e(params["id"])
        audience_id = params.get("audience_id")
        if audience_id:
            return http_client.request("GET", f"/audiences/{_e(audience_id)}/contacts/{cid}")
        qs = build_query({"domain": params.get("domain")})
        return http_client.request("GET", f"/contacts/{cid}{qs}")

    @classmethod
    def list(cls, params=None):
        """List contacts. Domain-first: ``domain`` is required on the flat
        ``/contacts`` list (names the pool); or pass ``audience_id`` for the
        nested list. ``segment_id`` filters either variant."""
        params = params or {}
        audience_id = params.get("audience_id")
        qs = build_query(
            {
                "domain": params.get("domain") if not audience_id else None,
                "limit": params.get("limit"),
                "after": params.get("after"),
                "before": params.get("before"),
                "segment_id": params.get("segment_id"),
            }
        )
        base = f"/audiences/{_e(audience_id)}/contacts" if audience_id else "/contacts"
        return http_client.request("GET", f"{base}{qs}")

    @classmethod
    def batch(cls, params):
        """Bulk-import contacts from a list — ``{"domain" | "audience_id",
        "contacts", "on_conflict"?}``. Upserts by email; max 10,000 per call.
        ``on_conflict='skip'`` leaves existing contacts untouched.

        Domain-first, like :meth:`create`: pass ``domain`` for the flat
        ``/contacts/batch`` API, or ``audience_id`` for the nested one. USE THIS
        for many contacts — one batch takes the account's contact-limit lock
        once, where a ``create()`` loop takes it per contact.

        Rows without a valid ``email`` are counted as ``skipped`` rather than
        failing the request, and ``properties`` are NOT checked against the
        contact-property registry here (unlike the single-contact writes).
        Waits at least 120s (the route's own budget), whatever
        ``senddart.timeout`` says.
        POST /contacts/batch, or POST /audiences/:id/contacts/batch"""
        qs = build_query({"on_conflict": params.get("on_conflict")})
        audience_id = params.get("audience_id")
        if audience_id:
            return http_client.request(
                "POST",
                f"/audiences/{_e(audience_id)}/contacts/batch{qs}",
                {"contacts": params["contacts"]},
            )
        # The nested route derives its pool from the path; only the flat route
        # takes ``domain`` (in the body, same as POST /contacts).
        body = {"contacts": params["contacts"]}
        domain = params.get("domain")
        if domain is not None:
            body["domain"] = domain
        return http_client.request("POST", f"/contacts/batch{qs}", body)

    @classmethod
    def import_csv(cls, params):
        """Bulk-import contacts from CSV. Upserts by email. By default every
        non-builtin CSV column is auto-registered as a custom property; pass
        ``create_properties=False`` for strict mode. ``segment_id`` adds every
        imported email to that segment. POST /audiences/:id/contacts/import

        Pass ``csv`` for inline text (max 5 MB and 10,000 rows), or a
        ``storage_key`` from :meth:`create_import_upload` for anything larger.
        ``mapping`` maps CSV headers to fields (``email``, ``first_name``,
        ``last_name``, ``unsubscribed``, ``ignore`` or a property key).

        The answer counts ``imported`` / ``updated`` / ``skipped`` and adds
        ``bad_rows`` (the first skipped rows, at most 20, as ``{"row",
        "reason"}`` — the header is row 1) and ``duplicate_rows`` (rows whose
        email already appeared earlier in the file).

        Waits at least 300s (the route's own budget), whatever
        ``senddart.timeout`` says."""
        qs = build_query(
            {
                "on_conflict": params.get("on_conflict"),
                "create_properties": (
                    "false" if params.get("create_properties") is False else None
                ),
                "segment_id": params.get("segment_id"),
            }
        )
        body = {}
        for key in ("csv", "storage_key", "file_name", "mapping"):
            if params.get(key) is not None:
                body[key] = params[key]
        return http_client.request(
            "POST", f"/audiences/{_e(params['audience_id'])}/contacts/import{qs}", body
        )

    @classmethod
    def create_import_upload(cls, params):
        """Mint a presigned direct-upload URL for a CSV too large to inline
        (up to 256 MB) — ``{"audience_id", "filename", "size"}``. PUT the file
        to the returned ``upload_url``, then pass the returned ``storage_key``
        to :meth:`import_csv`. POST /audiences/:id/contacts/import/upload

        The ``upload_url`` is a bearer credential — do not log it."""
        return http_client.request(
            "POST",
            f"/audiences/{_e(params['audience_id'])}/contacts/import/upload",
            {"filename": params["filename"], "size": params["size"]},
        )

    @classmethod
    def preview_import(cls, params):
        """Check an uploaded CSV before importing it — ``{"audience_id",
        "storage_key", "mapping"?}`` (the key from :meth:`create_import_upload`,
        after the PUT; ``mapping`` as in :meth:`import_csv`). Read-only:
        nothing is written. Returns
        ``{"object": "contact_import_preview", "file_name", "size_bytes",
        "has_header", "header_row", "header_is_data", "mapping", "columns",
        "property_keys", "source_rows", "valid_rows",
        "unique_contacts", "duplicate_rows", "invalid_rows",
        "existing_contacts", "new_contacts", "sample" (up to 20 contacts),
        "warnings"}``. Waits at least 300s (the route's own budget), whatever
        ``senddart.timeout`` says. POST /audiences/:id/contacts/import/preview"""
        body = {"storage_key": params["storage_key"]}
        if params.get("mapping") is not None:
            body["mapping"] = params["mapping"]
        return http_client.request(
            "POST",
            f"/audiences/{_e(params['audience_id'])}/contacts/import/preview",
            body,
        )

    @classmethod
    def update(cls, params):
        """Update a contact. On the flat API, pass ``domain`` when ``id`` is
        an EMAIL (disambiguates across pools). PATCH /contacts/:id"""
        body = dict(params)
        cid = _e(body.pop("id"))
        audience_id = body.pop("audience_id", None)
        domain = body.pop("domain", None)
        if audience_id:
            return http_client.request(
                "PATCH", f"/audiences/{_e(audience_id)}/contacts/{cid}", body
            )
        if domain is not None:
            body["domain"] = domain
        return http_client.request("PATCH", f"/contacts/{cid}", body)

    @classmethod
    def remove(cls, params):
        """Delete a contact — ``{"id", "domain"?, "audience_id"?}``. On the
        flat API, pass ``domain`` when ``id`` is an EMAIL."""
        cid = _e(params["id"])
        audience_id = params.get("audience_id")
        if audience_id:
            return http_client.request("DELETE", f"/audiences/{_e(audience_id)}/contacts/{cid}")
        qs = build_query({"domain": params.get("domain")})
        return http_client.request("DELETE", f"/contacts/{cid}{qs}")

    @classmethod
    def add_to_segment(cls, contact_id, segment_id, domain=None):
        """Add a contact to a segment. When ``contact_id`` is an EMAIL, pass
        ``domain`` to say which domain's contact is meant.
        POST /contacts/:id/segments/:segment_id"""
        qs = build_query({"domain": domain})
        return http_client.request(
            "POST", f"/contacts/{_e(contact_id)}/segments/{_e(segment_id)}{qs}"
        )

    @classmethod
    def remove_from_segment(cls, contact_id, segment_id, domain=None):
        """Remove a contact from a segment. When ``contact_id`` is an EMAIL,
        pass ``domain`` to say which domain's contact is meant.
        DELETE /contacts/:id/segments/:segment_id"""
        qs = build_query({"domain": domain})
        return http_client.request(
            "DELETE", f"/contacts/{_e(contact_id)}/segments/{_e(segment_id)}{qs}"
        )

    @classmethod
    def list_segments(cls, contact_id, params=None):
        """List the segments a contact belongs to (``id``/``name``/
        ``created_at`` only, not full segment objects). Called with no
        pagination params this returns up to 1,000 segments in one response,
        with ``has_more`` set when that cap bites — pass ``limit`` for normal
        1-100 paging. When ``contact_id`` is an EMAIL, pass ``domain`` in
        ``params`` to say which domain's contact is meant.
        GET /contacts/:id/segments"""
        qs = pick_query(params, ("limit", "after", "before", "domain"))
        return http_client.request("GET", f"/contacts/{_e(contact_id)}/segments{qs}")

    @classmethod
    def get_topics(cls, contact_id, params=None):
        """Get a contact's topic subscriptions. Called with no pagination
        params this returns up to 1,000 topics in one response, with
        ``has_more`` set when that cap bites. When ``contact_id`` is an EMAIL,
        pass ``domain`` in ``params`` to say which domain's contact is meant.
        GET /contacts/:id/topics"""
        qs = pick_query(params, ("limit", "after", "before", "domain"))
        return http_client.request("GET", f"/contacts/{_e(contact_id)}/topics{qs}")

    @classmethod
    def update_topics(cls, contact_id, params):
        """Update a contact's topic subscriptions — ``{"topics": [...],
        "domain"?}``; ``domain`` says which domain's contact is meant when
        ``contact_id`` is an EMAIL. PATCH /contacts/:id/topics"""
        return http_client.request("PATCH", f"/contacts/{_e(contact_id)}/topics", params)
