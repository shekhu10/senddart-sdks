package com.senddart.resources;

import com.senddart.ListParams;
import com.senddart.SendDartResponse;
import com.senddart.http.ApiClient;

import java.util.LinkedHashMap;
import java.util.Map;

/** Audiences — {@code senddart.audiences()}. */
public final class Audiences extends Resource {
    public Audiences(ApiClient api) { super(api); }

    /** {@code POST /audiences} */
    public SendDartResponse create(String name) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        return api.request("POST", "/audiences", body);
    }

    /** {@code GET /audiences/:id} */
    public SendDartResponse get(String id) {
        return api.request("GET", "/audiences/" + api.pathSegment(id));
    }

    /**
     * List audiences. This route always applies a limit — with no pagination
     * params you get the first 20. {@code GET /audiences}
     */
    public SendDartResponse list() { return list(null); }

    public SendDartResponse list(ListParams params) {
        return api.request("GET", "/audiences" + paginate(params));
    }

    /**
     * Import contacts from a link-shared Google Sheet — header columns become
     * contact properties; rows land in a fresh segment. The answer carries
     * {@code bad_rows} (the first skipped rows, at most 20, as {@code {row,
     * reason}} by spreadsheet row number) and {@code duplicate_rows} (rows that
     * repeated an email from an earlier row), as the CSV import does. At the
     * plan's segment limit the contacts are still imported but no segment is
     * made: {@code segment_id} and {@code segment_name} are null and
     * {@code segment_skipped} is {@code {reason: "segment_limit_reached",
     * message}}.
     * {@code POST /audiences/:id/contacts/import-sheet}
     */
    public SendDartResponse importSheet(String audienceId, String url) {
        return importSheet(audienceId, url, null);
    }

    public SendDartResponse importSheet(String audienceId, String url, String segmentName) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("url", url);
        if (segmentName != null) body.put("segment_name", segmentName);
        return api.request("POST", "/audiences/" + api.pathSegment(audienceId) + "/contacts/import-sheet", body);
    }

    /** Rename an audience. {@code PATCH /audiences/:id} */
    public SendDartResponse update(String id, String name) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        return api.request("PATCH", "/audiences/" + api.pathSegment(id), body);
    }

    /** {@code DELETE /audiences/:id} */
    public SendDartResponse remove(String id) {
        return api.request("DELETE", "/audiences/" + api.pathSegment(id));
    }
}
