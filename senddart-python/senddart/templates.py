"""Templates resource (incl. duplicate + publish)."""

from typing import Any, Dict, List, TypedDict, Union

from . import http_client
from .http_client import path_escape as _e, pick_query

CreateParams = TypedDict(
    "CreateParams",
    {
        "name": str,  # required
        "alias": str,  # optional stable handle for sending by alias
        "subject": Union[str, None],
        "from": Union[str, None],
        "reply_to": Union[str, List[str]],
        "html": Union[str, None],
        "text": Union[str, None],
        "variables": List[Dict[str, Any]],  # [{key, type?, fallback_value?}]
    },
    total=False,
)

UpdateParams = TypedDict(
    "UpdateParams",
    {
        "name": str,
        "alias": str,
        "subject": Union[str, None],
        "from": Union[str, None],
        "reply_to": Union[str, List[str]],
        "html": Union[str, None],
        "text": Union[str, None],
        "variables": List[Dict[str, Any]],
    },
    total=False,
)


class ListParams(TypedDict, total=False):
    limit: int
    after: str
    before: str
    folder_id: str  # only templates in this folder; 'root' = not in any folder


class DuplicateParams(TypedDict, total=False):
    name: str
    alias: str


class Templates:
    """``senddart.Templates`` — the /templates endpoints."""

    CreateParams = CreateParams
    UpdateParams = UpdateParams
    ListParams = ListParams
    DuplicateParams = DuplicateParams

    @classmethod
    def create(cls, params):
        """Create a template. POST /templates"""
        return http_client.request("POST", "/templates", params)

    @classmethod
    def get(cls, template_id):
        """Retrieve a template (carries ``folder_id`` and ``created_by``).
        GET /templates/:id"""
        return http_client.request("GET", f"/templates/{_e(template_id)}")

    @classmethod
    def list(cls, params=None):
        """List templates, optionally only one folder's (``folder_id``, or
        ``"root"`` for those in no folder). ``search`` keeps templates whose
        name, alias or subject contains the text (case-insensitive, at most 200
        characters) and ``status`` only ``"draft"`` or only ``"published"``
        ones. Rows carry ``folder_id``. GET /templates"""
        qs = pick_query(params, ("limit", "after", "before", "folder_id", "search", "status"))
        return http_client.request("GET", f"/templates{qs}")

    @classmethod
    def update(cls, template_id, params):
        """Update a template. PATCH /templates/:id"""
        return http_client.request("PATCH", f"/templates/{_e(template_id)}", params)

    @classmethod
    def duplicate(cls, template_id, params=None):
        """Duplicate a template. POST /templates/:id/duplicate"""
        return http_client.request(
            "POST",
            f"/templates/{_e(template_id)}/duplicate",
            params if params is not None else {},
        )

    @classmethod
    def publish(cls, template_id):
        """Publish a template (make its latest draft live).
        POST /templates/:id/publish"""
        return http_client.request("POST", f"/templates/{_e(template_id)}/publish")

    @classmethod
    def remove(cls, template_id):
        """Delete a template. DELETE /templates/:id"""
        return http_client.request("DELETE", f"/templates/{_e(template_id)}")
