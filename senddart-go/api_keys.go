package senddart

import (
	"context"
	"encoding/json"
	"net/http"
)

// ApiKey is an API key as returned by ApiKeys.List (GET /api-keys).
type ApiKey struct {
	// Id is a string-encoded integer.
	Id string `json:"id"`
	// Object is omitted on list rows.
	Object string `json:"object,omitempty"`
	Name   string `json:"name"`
	// Token is the non-secret 8-character display prefix of the key (e.g.
	// "mb_ab12"); empty for legacy keys with no stored prefix. The full secret
	// is shown once, when the key is created (ApiKeys.Create or the
	// dashboard). There is no "mb_live_" prefix.
	Token string `json:"token"`
	// Permission is derived from the key's scopes: "full_access" |
	// "sending_access".
	Permission string `json:"permission"`
	// DomainId is set when the key is scoped to exactly one sending domain
	// (legacy).
	DomainId string `json:"domain_id"`
	// DomainIds lists the domains the key is scoped to; nil when unscoped.
	DomainIds []string `json:"domain_ids"`
	CreatedAt string   `json:"created_at"`
	// LastUsedAt is the last time the key authenticated a request; empty if
	// never used.
	LastUsedAt string `json:"last_used_at"`
	// TotalUses counts the requests the key has authenticated since usage
	// counting began.
	TotalUses int `json:"total_uses"`
	// CreatedBy is the email of whoever created the key; empty when not
	// recorded.
	CreatedBy string `json:"created_by"`
}

// API key permissions (ApiKey.Permission, CreateApiKeyRequest.Permission,
// UpdateApiKeyRequest.Permission).
const (
	ApiKeyFullAccess    = "full_access"
	ApiKeySendingAccess = "sending_access"
)

// CreateApiKeyRequest is the payload for POST /api-keys.
type CreateApiKeyRequest struct {
	Name string `json:"name"`
	// Permission is ApiKeyFullAccess (the server default) or
	// ApiKeySendingAccess.
	Permission string `json:"permission,omitempty"`
	// DomainId or DomainIds restricts a sending-access key to those domains
	// (not both). A full-access key always covers every domain.
	DomainId  string   `json:"domain_id,omitempty"`
	DomainIds []string `json:"domain_ids,omitempty"`
}

// CreateApiKeyResponse carries the new key. Token is the FULL secret, shown
// only here — store it now.
type CreateApiKeyResponse struct {
	Object    string   `json:"object"`
	Id        string   `json:"id"`
	Token     string   `json:"token"`
	DomainId  string   `json:"domain_id"`
	DomainIds []string `json:"domain_ids"`
}

// UpdateApiKeyRequest is the payload for PATCH /api-keys/:id. It edits
// metadata only; the secret is immutable (mint a new key to rotate). Set at
// least one field.
type UpdateApiKeyRequest struct {
	Name string
	// Permission is ApiKeyFullAccess or ApiKeySendingAccess; switching to
	// full access clears any domain restriction.
	Permission string
	DomainId   string
	// DomainIds replaces the domain restriction. Nil leaves it; a non-nil
	// empty slice clears it.
	DomainIds []string
}

// MarshalJSON sends only the fields that are set, and a non-nil empty
// DomainIds as [] (clears the restriction).
func (r UpdateApiKeyRequest) MarshalJSON() ([]byte, error) {
	body := map[string]any{}
	if r.Name != "" {
		body["name"] = r.Name
	}
	if r.Permission != "" {
		body["permission"] = r.Permission
	}
	if r.DomainId != "" {
		body["domain_id"] = r.DomainId
	}
	if r.DomainIds != nil {
		body["domain_ids"] = r.DomainIds
	}
	return json.Marshal(body)
}

// ApiKeysService handles the /api-keys endpoints.
//
// Creating, updating and revoking keys needs a FULL-ACCESS key (or a
// dashboard session). A sending-access key is refused with 401
// restricted_api_key, so a leaked sending key cannot mint itself a
// replacement or widen its own access.
type ApiKeysService struct {
	client *Client
}

// List lists API keys (revoked ones excluded), showing only the non-secret
// display prefix of each. Pass nil to get every key — this endpoint only pages
// when you supply pagination params. GET /api-keys
func (s *ApiKeysService) List(params *ListParams) (*ListResponse[ApiKey], error) {
	return s.ListWithContext(context.Background(), params)
}

// ListWithContext lists API keys. GET /api-keys
func (s *ApiKeysService) ListWithContext(ctx context.Context, params *ListParams) (*ListResponse[ApiKey], error) {
	return request[ListResponse[ApiKey]](ctx, s.client, http.MethodGet, listPath("/api-keys", params), nil, nil)
}

// Create creates an API key (201); the full secret is in the response only.
// Needs a full-access key. POST /api-keys
func (s *ApiKeysService) Create(params *CreateApiKeyRequest) (*CreateApiKeyResponse, error) {
	return s.CreateWithContext(context.Background(), params)
}

// CreateWithContext creates an API key. POST /api-keys
func (s *ApiKeysService) CreateWithContext(ctx context.Context, params *CreateApiKeyRequest) (*CreateApiKeyResponse, error) {
	return request[CreateApiKeyResponse](ctx, s.client, http.MethodPost, "/api-keys", params, nil)
}

// Update renames a key or changes its permission or domain restriction.
// Needs a full-access key. PATCH /api-keys/:id
func (s *ApiKeysService) Update(id string, params *UpdateApiKeyRequest) (*ApiKey, error) {
	return s.UpdateWithContext(context.Background(), id, params)
}

// UpdateWithContext updates an API key. PATCH /api-keys/:id
func (s *ApiKeysService) UpdateWithContext(ctx context.Context, id string, params *UpdateApiKeyRequest) (*ApiKey, error) {
	return request[ApiKey](ctx, s.client, http.MethodPatch, "/api-keys/"+esc(id), params, nil)
}

// Remove revokes an API key. Needs a full-access key. DELETE /api-keys/:id
func (s *ApiKeysService) Remove(id string) (*RemovedResponse, error) {
	return s.RemoveWithContext(context.Background(), id)
}

// RemoveWithContext revokes an API key. DELETE /api-keys/:id
func (s *ApiKeysService) RemoveWithContext(ctx context.Context, id string) (*RemovedResponse, error) {
	return request[RemovedResponse](ctx, s.client, http.MethodDelete, "/api-keys/"+esc(id), nil, nil)
}
