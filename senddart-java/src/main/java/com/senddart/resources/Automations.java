package com.senddart.resources;

import com.senddart.ListParams;
import com.senddart.SendDartResponse;
import com.senddart.http.ApiClient;
import com.senddart.http.Query;
import com.senddart.requests.AutomationAiRequest;
import com.senddart.requests.AutomationStep;
import com.senddart.requests.CreateAutomationRequest;
import com.senddart.requests.ListAutomationRunsParams;
import com.senddart.requests.UpdateAutomationRequest;
import com.senddart.requests.UpdateAutomationStepRequest;

/**
 * Automations (DOMAIN-FIRST) — {@code domain} is REQUIRED on create; only
 * {@code events().send(...)} calls carrying the same domain trigger them.
 */
public final class Automations extends Resource {
    public Automations(ApiClient api) { super(api); }

    /** {@code POST /automations} — {@code domain} is required on the request. */
    public SendDartResponse create(CreateAutomationRequest request) {
        return api.request("POST", "/automations", request);
    }

    /** {@code GET /automations/:id} */
    public SendDartResponse get(String id) {
        return api.request("GET", "/automations/" + api.pathSegment(id));
    }

    /**
     * List automations. Each list row also carries {@code runs} (its run
     * count), which {@link #get(String)} does not. A row's {@code status} may
     * read {@code draining}: disabled, with contacts still mid-flow.
     * {@code GET /automations}
     */
    public SendDartResponse list() { return list(null); }

    public SendDartResponse list(ListParams params) {
        return api.request("GET", "/automations" + paginate(params));
    }

    /**
     * Enabling an automation whose contacts have waited more than an hour is a
     * {@code 409 waiting_enrollments} — read {@code SendDartException#getWaiting()}
     * / {@code getOldest()} and repeat with {@code onWaiting("resume")} or
     * {@code onWaiting("skip_waiting")}. It is not retried automatically.
     * {@code PATCH /automations/:id}
     */
    public SendDartResponse update(String id, UpdateAutomationRequest request) {
        return api.request("PATCH", "/automations/" + api.pathSegment(id), request);
    }

    /**
     * Append a step. The automation must be DISABLED first, and the trigger is
     * set on the automation rather than added as a step (both are 422s).
     * {@code POST /automations/:id/steps}
     */
    public SendDartResponse addStep(String id, AutomationStep step) {
        return api.request("POST", "/automations/" + api.pathSegment(id) + "/steps", step);
    }

    /**
     * Replace a step's type and config. The automation must be DISABLED first,
     * and {@code type} is required even when only the config changes — the
     * step's graph {@code key} and {@code position} are NOT editable here, see
     * {@link UpdateAutomationStepRequest}.
     * {@code PATCH /automations/:id/steps/:stepId}
     */
    public SendDartResponse updateStep(String id, String stepId, UpdateAutomationStepRequest step) {
        return api.request("PATCH", "/automations/" + api.pathSegment(id) + "/steps/" + api.pathSegment(stepId), step);
    }

    /** Delete a step. The automation must be DISABLED first. {@code DELETE /automations/:id/steps/:stepId} */
    public SendDartResponse deleteStep(String id, String stepId) {
        return api.request("DELETE", "/automations/" + api.pathSegment(id) + "/steps/" + api.pathSegment(stepId));
    }

    /** List an automation's runs. {@code GET /automations/:id/runs} */
    public SendDartResponse runs(String id) { return runs(id, (ListParams) null); }

    public SendDartResponse runs(String id, ListParams params) {
        return api.request("GET", "/automations/" + api.pathSegment(id) + "/runs" + paginate(params));
    }

    /**
     * List an automation's runs, optionally filtered by one or more run
     * statuses and a {@code created_after} / {@code created_before} window
     * (filtering is applied before pagination).
     * {@code GET /automations/:id/runs?status=}
     */
    public SendDartResponse runs(String id, ListAutomationRunsParams params) {
        Query q = new Query();
        if (params != null) {
            q.add("limit", params.getLimit())
             .add("after", params.getAfter())
             .add("before", params.getBefore())
             .add("status", params.getStatus())
             .add("created_after", params.getCreatedAfter())
             .add("created_before", params.getCreatedBefore());
        }
        return api.request("GET", "/automations/" + api.pathSegment(id) + "/runs" + q);
    }

    /** Retrieve a single run with its step trace. {@code GET /automations/:id/runs/:runId} */
    public SendDartResponse getRun(String id, String runId) {
        return api.request("GET", "/automations/" + api.pathSegment(id) + "/runs/" + api.pathSegment(runId));
    }

    /**
     * Stop one running run: the contact leaves the flow at the step it was on
     * and the run ends {@code cancelled}. Answers {@code { object:
     * 'automation_run', id, automation_id, status, cancelled }} — a run that had
     * already finished comes back with its own status and
     * {@code cancelled: false}. Needs write scope.
     * {@code POST /automations/:id/runs/:runId/cancel}
     */
    public SendDartResponse cancelRun(String id, String runId) {
        return api.request("POST", "/automations/" + api.pathSegment(id) + "/runs/" + api.pathSegment(runId) + "/cancel");
    }

    /**
     * Build the automation's steps from a natural-language prompt. Requires a
     * STOPPED automation and spends AI credits.
     * {@code POST /automations/:id/ai}
     */
    public SendDartResponse createWithAi(String id, AutomationAiRequest request) {
        return api.request("POST", "/automations/" + api.pathSegment(id) + "/ai", request);
    }

    /** Shorthand for {@link #createWithAi(String, AutomationAiRequest)} with just a prompt. */
    public SendDartResponse createWithAi(String id, String prompt) {
        return createWithAi(id, AutomationAiRequest.builder().prompt(prompt).build());
    }

    /** Stop an automation — prevents new runs; in-progress runs finish. {@code POST /automations/:id/stop} */
    public SendDartResponse stop(String id) {
        return api.request("POST", "/automations/" + api.pathSegment(id) + "/stop");
    }

    /**
     * Copy an automation (steps and connections). The copy starts
     * {@code disabled}; answers 201 with the full new automation.
     * {@code POST /automations/:id/duplicate}
     */
    public SendDartResponse duplicate(String id) {
        return api.request("POST", "/automations/" + api.pathSegment(id) + "/duplicate");
    }

    /** {@code DELETE /automations/:id} */
    public SendDartResponse remove(String id) {
        return api.request("DELETE", "/automations/" + api.pathSegment(id));
    }
}
