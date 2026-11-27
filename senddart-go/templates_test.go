package senddart

import (
	"io"
	"net/http"
	"testing"
)

func TestTemplatesListReturnsReducedRows(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodGet || r.URL.Path != "/templates" {
			t.Errorf("%s %s, want GET /templates", r.Method, r.URL.Path)
		}
		if got := r.URL.Query().Get("limit"); got != "5" {
			t.Errorf("limit = %q, want 5 — pagination params must reach the route", got)
		}
		// The list serializer sends ONLY these keys — no object, from, reply_to,
		// text, current_version_id or variables.
		w.Write([]byte(`{"object":"list","has_more":false,"data":[{"id":"tpl_1","name":"Welcome",` +
			`"subject":"Hi","html":"<p>Hi</p>","status":"published",` +
			`"published_at":"2026-08-08T10:00:00.000Z","created_at":"2026-08-01T10:00:00.000Z",` +
			`"updated_at":"2026-08-08T10:00:00.000Z","alias":"welcome",` +
			`"has_unpublished_versions":false}]}`))
	})

	list, err := client.Templates.List(&ListParams{Limit: 5})
	if err != nil {
		t.Fatalf("List: %v", err)
	}
	// Compile-time guard: widening this back to the full Template would promise
	// a from/reply_to/text/variables the route never sends, and would hand
	// callers empty strings and nil slices rather than an error.
	var _ *ListResponse[TemplateListItem] = list

	if len(list.Data) != 1 {
		t.Fatalf("data = %+v, want one row", list.Data)
	}
	row := list.Data[0]
	if row.Id != "tpl_1" || row.Name != "Welcome" || row.Subject != "Hi" || row.Html == "" {
		t.Errorf("reduced row not decoded: %+v", row)
	}
	if row.Status != "published" || row.Alias != "welcome" || row.PublishedAt == "" || row.UpdatedAt == "" {
		t.Errorf("reduced row not decoded: %+v", row)
	}
}

func TestTemplatesUpdateClearsFieldsWithExplicitNull(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		body := decodeBody(t, r)
		for _, key := range []string{"alias", "subject", "from", "reply_to", "html", "text"} {
			value, present := body[key]
			if !present || value != nil {
				t.Errorf("%s = %v (present=%v), want null", key, value, present)
			}
		}
		if body["name"] != "Receipt" {
			t.Errorf("name = %v, want Receipt", body["name"])
		}
		w.Write([]byte(`{"id":"tpl_1"}`))
	})

	_, err := client.Templates.Update("tpl_1", &UpdateTemplateRequest{
		Name:    "Receipt",
		Alias:   Clear[string](),
		Subject: Clear[string](),
		From:    Clear[string](),
		ReplyTo: Clear[[]string](),
		Html:    Clear[string](),
		Text:    Clear[string](),
	})
	if err != nil {
		t.Fatalf("Update: %v", err)
	}
}

// Variables: nil is left out, a non-nil empty slice is sent as [] and removes
// every declared variable; the Null fields keep marshalling as before.
func TestTemplatesUpdateCanClearVariables(t *testing.T) {
	var bodies []string
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		raw, _ := io.ReadAll(r.Body)
		bodies = append(bodies, string(raw))
		w.Write([]byte(`{"object":"template","id":"tpl_1"}`))
	})
	updates := []*UpdateTemplateRequest{
		{Variables: []TemplateVariableInput{}},
		{Name: "Receipt", Subject: Clear[string](), Variables: []TemplateVariableInput{}},
		{Name: "Receipt", Html: Set("<p>Hi</p>")},
	}
	want := []string{
		`{"variables":[]}`,
		`{"name":"Receipt","subject":null,"variables":[]}`,
		`{"name":"Receipt","html":"\u003cp\u003eHi\u003c/p\u003e"}`,
	}
	for i, u := range updates {
		if _, err := client.Templates.Update("tpl_1", u); err != nil {
			t.Fatal(err)
		}
		if bodies[i] != want[i] {
			t.Errorf("update %d body = %s, want %s", i, bodies[i], want[i])
		}
	}
}

// Search and Status narrow the list on the server; they combine with the
// folder filter, and an unset one is not sent.
func TestTemplatesListFilteredSearchAndStatus(t *testing.T) {
	var queries []string
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodGet || r.URL.Path != "/templates" {
			t.Errorf("%s %s, want GET /templates", r.Method, r.URL.Path)
		}
		queries = append(queries, r.URL.RawQuery)
		w.Write([]byte(`{"object":"list","has_more":false,"data":[]}`))
	})
	requests := []*ListTemplatesRequest{
		{Search: "order receipt", Status: "published", FolderId: "fld_1"},
		{Status: "draft"},
		{Limit: 5},
		nil,
	}
	want := []string{
		"folder_id=fld_1&search=order+receipt&status=published",
		"status=draft",
		"limit=5",
		"",
	}
	for i, req := range requests {
		if _, err := client.Templates.ListFiltered(req); err != nil {
			t.Fatal(err)
		}
		if queries[i] != want[i] {
			t.Errorf("query %d = %q, want %q", i, queries[i], want[i])
		}
	}
}
