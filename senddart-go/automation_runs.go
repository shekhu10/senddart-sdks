package senddart

import (
	"context"
	"net/http"
)

// AutomationStatusDraining is the list status of a disabled automation that
// still has contacts mid-flow (Automations.List rows only).
const AutomationStatusDraining = "draining"

// AutomationRunCancelResult answers Automations.CancelRun.
type AutomationRunCancelResult struct {
	// Object is "automation_run".
	Object       string `json:"object"`
	Id           string `json:"id"`
	AutomationId string `json:"automation_id"`
	// Status is "cancelled", or the run's own status when it had already
	// finished (then Cancelled is false).
	Status    string `json:"status"`
	Cancelled bool   `json:"cancelled"`
}

// CancelRun stops one running run: the contact leaves the flow at the step it
// was on. A run that already finished is returned unchanged.
// POST /automations/:id/runs/:run_id/cancel
func (s *AutomationsService) CancelRun(id, runId string) (*AutomationRunCancelResult, error) {
	return s.CancelRunWithContext(context.Background(), id, runId)
}

// CancelRunWithContext stops one running run.
// POST /automations/:id/runs/:run_id/cancel
func (s *AutomationsService) CancelRunWithContext(ctx context.Context, id, runId string) (*AutomationRunCancelResult, error) {
	return request[AutomationRunCancelResult](ctx, s.client, http.MethodPost, "/automations/"+esc(id)+"/runs/"+esc(runId)+"/cancel", nil, nil)
}
