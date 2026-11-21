package senddart

import (
	"errors"
	"net/http"
	"reflect"
	"testing"
)

func TestApiKeysListPagination(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/api-keys" {
			t.Errorf("path = %s", r.URL.Path)
		}
		if got := r.URL.Query().Get("limit"); got != "5" {
			t.Errorf("limit = %q, want 5", got)
		}
		w.Write([]byte(`{"object":"list","has_more":true,"data":[{"id":"42","name":"CI","token":"mb_ab12","permission":"full_access","domain_id":null,"domain_ids":null,"created_at":"2026-08-08T00:00:00Z","last_used_at":null}]}`))
	})

	list, err := client.ApiKeys.List(&ListParams{Limit: 5})
	if err != nil {
		t.Fatalf("List: %v", err)
	}
	if !list.HasMore || list.Data[0].Id != "42" || list.Data[0].Token != "mb_ab12" {
		t.Errorf("unexpected list: %+v", list)
	}
}

// Passing nil sends no pagination params at all, which is what makes this
// endpoint return every key.
func TestApiKeysListNilParamsSendsNoQuery(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		if r.URL.RawQuery != "" {
			t.Errorf("query = %q, want empty", r.URL.RawQuery)
		}
		w.Write([]byte(`{"object":"list","has_more":false,"data":[]}`))
	})

	if _, err := client.ApiKeys.List(nil); err != nil {
		t.Fatalf("List: %v", err)
	}
}

// A full-access key may now create, update and revoke keys (a sending-only
// key gets 401 restricted_api_key), so the service exposes exactly those
// methods next to List. The reflection check keeps the surface deliberate.
func TestApiKeysServiceSurface(t *testing.T) {
	want := map[string]bool{
		"List": true, "ListWithContext": true,
		"Create": true, "CreateWithContext": true,
		"Update": true, "UpdateWithContext": true,
		"Remove": true, "RemoveWithContext": true,
	}

	typ := reflect.TypeOf(&ApiKeysService{})
	for i := 0; i < typ.NumMethod(); i++ {
		name := typ.Method(i).Name
		if !want[name] {
			t.Errorf("ApiKeysService exposes unexpected %q", name)
		}
		delete(want, name)
	}
	for name := range want {
		t.Errorf("ApiKeysService is missing %q", name)
	}
}

func TestApiKeysCreate(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		expectCall(t, r, http.MethodPost, "/api-keys")
		body := decodeBody(t, r)
		ids, _ := body["domain_ids"].([]any)
		if body["name"] != "Production" || body["permission"] != "sending_access" || len(ids) != 1 || ids[0] != "dom_1" {
			t.Errorf("body = %#v", body)
		}
		if _, ok := body["domain_id"]; ok {
			t.Errorf("empty domain_id must be omitted: %#v", body)
		}
		w.WriteHeader(http.StatusCreated)
		w.Write([]byte(`{"id":"7","object":"api_key","token":"mb_secret_full","domain_id":"dom_1","domain_ids":["dom_1"]}`))
	})

	res, err := client.ApiKeys.Create(&CreateApiKeyRequest{Name: "Production", Permission: ApiKeySendingAccess, DomainIds: []string{"dom_1"}})
	if err != nil {
		t.Fatalf("Create: %v", err)
	}
	if res.Id != "7" || res.Token != "mb_secret_full" || res.DomainId != "dom_1" || len(res.DomainIds) != 1 {
		t.Errorf("result = %+v", res)
	}
}

func TestApiKeysUpdateSendsOnlySetFields(t *testing.T) {
	var bodies []map[string]any
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		expectCall(t, r, http.MethodPatch, "/api-keys/7")
		bodies = append(bodies, decodeBody(t, r))
		w.Write([]byte(`{"id":"7","object":"api_key","name":"CI","token":"mb_ab12","permission":"sending_access","domain_id":null,"domain_ids":null,"total_uses":3,"created_by":null}`))
	})

	res, err := client.ApiKeys.Update("7", &UpdateApiKeyRequest{Name: "CI"})
	if err != nil {
		t.Fatalf("Update: %v", err)
	}
	if res.Object != "api_key" || res.Name != "CI" || res.Permission != "sending_access" || res.TotalUses != 3 {
		t.Errorf("result = %+v", res)
	}
	if _, err := client.ApiKeys.Update("7", &UpdateApiKeyRequest{DomainIds: []string{}}); err != nil {
		t.Fatalf("Update: %v", err)
	}
	if len(bodies[0]) != 1 || bodies[0]["name"] != "CI" {
		t.Errorf("name-only body = %#v", bodies[0])
	}
	if ids, ok := bodies[1]["domain_ids"].([]any); !ok || len(ids) != 0 || len(bodies[1]) != 1 {
		t.Errorf("clearing body = %#v, want domain_ids: []", bodies[1])
	}
}

func TestApiKeysRemove(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		expectCall(t, r, http.MethodDelete, "/api-keys/7")
		w.Write([]byte(`{"object":"api_key","id":"7","deleted":true}`))
	})

	res, err := client.ApiKeys.Remove("7")
	if err != nil {
		t.Fatalf("Remove: %v", err)
	}
	if !res.Deleted || res.Id != "7" || res.Object != "api_key" {
		t.Errorf("result = %+v", res)
	}
}

// A sending-only key is refused with 401 restricted_api_key.
func TestApiKeysCreateRestrictedKey(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusUnauthorized)
		w.Write([]byte(`{"statusCode":401,"name":"restricted_api_key","message":"This API key is restricted to only send emails."}`))
	})

	_, err := client.ApiKeys.Create(&CreateApiKeyRequest{Name: "x"})
	var apiErr *SendDartError
	if !errors.As(err, &apiErr) || apiErr.StatusCode != 401 || apiErr.Name != "restricted_api_key" {
		t.Fatalf("err = %v, want 401 restricted_api_key", err)
	}
}

func TestApiKeysListUsageFields(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		w.Write([]byte(`{"object":"list","has_more":false,"data":[` +
			`{"id":"1","name":"prod","total_uses":1234,"created_by":"ops@yourdomain.com"},` +
			`{"id":"2","name":"legacy","total_uses":0,"created_by":null}]}`))
	})

	res, err := client.ApiKeys.List(nil)
	if err != nil {
		t.Fatalf("List: %v", err)
	}
	if res.Data[0].TotalUses != 1234 || res.Data[0].CreatedBy != "ops@yourdomain.com" {
		t.Errorf("row 0 = %+v", res.Data[0])
	}
	if res.Data[1].TotalUses != 0 || res.Data[1].CreatedBy != "" {
		t.Errorf("row 1 = %+v, want a null created_by as empty", res.Data[1])
	}
}
