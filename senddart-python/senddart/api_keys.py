"""API keys resource."""

from typing import List, TypedDict, Union

from . import http_client
from .http_client import paginate, path_escape as _e


class CreateParams(TypedDict, total=False):
    name: str  # required, at most 50 characters
    permission: str  # 'full_access' (default) | 'sending_access'
    domain_id: str  # restrict a sending_access key to one domain
    domain_ids: List[str]  # ... or to several


class UpdateParams(TypedDict, total=False):
    name: str
    permission: str  # switching to full_access clears any domain restriction
    domain_id: Union[str, None]
    domain_ids: Union[List[str], None]


class ApiKeys:
    """``senddart.ApiKeys`` — the /api-keys endpoints.

    Creating, updating and revoking a key needs a FULL-ACCESS key (or a
    signed-in dashboard session). A sending-only key is refused with 401
    ``restricted_api_key``, so a leaked sending key cannot mint itself a
    full-access one."""

    CreateParams = CreateParams
    UpdateParams = UpdateParams

    @classmethod
    def create(cls, params):
        """Create a key. A domain restriction is only valid on a
        ``sending_access`` key. Returns ``{"id", "object": "api_key", "token",
        "domain_id", "domain_ids"}`` — ``token`` is the secret, shown ONCE.
        POST /api-keys"""
        return http_client.request("POST", "/api-keys", params)

    @classmethod
    def list(cls, params=None):
        """List API keys (non-secret prefixes only; revoked keys excluded).
        Called with no pagination params this returns up to 1,000 keys in one
        response, with ``has_more`` set when that cap bites. Each row carries
        ``total_uses`` (requests the key has authenticated) and ``created_by``
        (creator's email, or ``None`` when not recorded). GET /api-keys"""
        return http_client.request("GET", f"/api-keys{paginate(params)}")

    @classmethod
    def update(cls, key_id, params):
        """Change a key's ``name``, ``permission`` or domain restriction
        (the secret itself never changes). Returns the ``api_key`` row.
        PATCH /api-keys/:id"""
        return http_client.request("PATCH", f"/api-keys/{_e(key_id)}", params)

    @classmethod
    def remove(cls, key_id):
        """Revoke a key. Returns ``{"object": "api_key", "id", "deleted":
        True}``. DELETE /api-keys/:id"""
        return http_client.request("DELETE", f"/api-keys/{_e(key_id)}")
