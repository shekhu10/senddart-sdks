package senddart

import (
	"net/http"
	"testing"
)

func TestAccountGet(t *testing.T) {
	client := newTestClient(t, func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodGet || r.URL.Path != "/user" {
			t.Errorf("%s %s, want GET /user", r.Method, r.URL.Path)
		}
		assertAuth(t, r)
		w.Write([]byte(`{"id":42,"email":"owner@yourdomain.com","plan":"free","stored_plan":"pro",` +
			`"plan_expires_at":"2026-10-01T00:00:00.000Z","account_status":"active",` +
			`"timezone_name":null,"timezone_offset":-300,"created_at":"2025-01-01T00:00:00.000Z"}`))
	})

	a, err := client.Account.Get()
	if err != nil {
		t.Fatalf("Get: %v", err)
	}
	if a.Id != 42 || a.Email != "owner@yourdomain.com" || a.Plan != "free" || a.StoredPlan != "pro" {
		t.Errorf("account = %+v", a)
	}
	if a.AccountStatus != AccountStatusActive || a.CreatedAt == "" {
		t.Errorf("account = %+v", a)
	}
	if a.PlanExpiresAt == nil || *a.PlanExpiresAt != "2026-10-01T00:00:00.000Z" {
		t.Errorf("PlanExpiresAt = %v", a.PlanExpiresAt)
	}
	if a.TimezoneName != nil {
		t.Errorf("TimezoneName = %v, want nil for null", *a.TimezoneName)
	}
	if a.TimezoneOffset == nil || *a.TimezoneOffset != -300 {
		t.Errorf("TimezoneOffset = %v, want -300", a.TimezoneOffset)
	}
}
