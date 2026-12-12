package com.senddart.resources;

import com.senddart.ListParams;
import com.senddart.SendDartResponse;
import com.senddart.http.ApiClient;
import com.senddart.http.Query;
import com.senddart.http.Urls;
import com.senddart.requests.BatchContactsRequest;
import com.senddart.requests.CreateContactRequest;
import com.senddart.requests.ImportContactsRequest;
import com.senddart.requests.ListContactsParams;
import com.senddart.requests.UpdateContactRequest;
import com.senddart.requests.UpdateContactTopicsRequest;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Contacts (DOMAIN-FIRST) — {@code senddart.contacts()}. Each sending
 * domain has its own contact pool: the flat {@code /contacts} API requires a
 * {@code domain}, while the nested {@code /audiences/:id/contacts} API derives
 * the pool from the audience in the path. The same email address on two
 * domains is two records with separate consent.
 */
public final class Contacts extends Resource {
    public Contacts(ApiClient api) { super(api); }

    /**
     * Create a contact. Returns the slim ack {@code { object: 'contact', id }}.
     * Pass {@code domain} on the builder for the flat API (required there) or
     * {@code audienceId} for the nested API.
     */
    public SendDartResponse create(CreateContactRequest request) {
        if (request.getAudienceId() != null) {
            return api.request("POST", "/audiences/" + api.pathSegment(request.getAudienceId()) + "/contacts", request.toMap());
        }
        Map<String, Object> body = new LinkedHashMap<>(request.toMap());
        // Only send `domain` when it is set: an explicit null would be reported
        // as "`domain` (null) is not one of your domains" instead of the
        // clearer "`domain` is required" the server emits for an absent one.
        if (request.getDomain() != null) body.put("domain", request.getDomain());
        return api.request("POST", "/contacts", body);
    }

    /** Retrieve a contact by id (exact — no domain needed). {@code GET /contacts/:id} */
    public SendDartResponse get(String id) {
        return api.request("GET", "/contacts/" + api.pathSegment(id));
    }

    /**
     * Retrieve a contact by id or EMAIL; {@code domain} picks the pool when an
     * email exists in several domains' pools. {@code GET /contacts/:id?domain=}
     */
    public SendDartResponse get(String id, String domain) {
        Query q = new Query().add("domain", domain);
        return api.request("GET", "/contacts/" + api.pathSegment(id) + q);
    }

    /** Retrieve a contact via the nested API. {@code GET /audiences/:audienceId/contacts/:id} */
    public SendDartResponse getByAudience(String audienceId, String id) {
        return api.request("GET", "/audiences/" + api.pathSegment(audienceId) + "/contacts/" + api.pathSegment(id));
    }

    /** List a domain pool's contacts (shortcut for the flat API). */
    public SendDartResponse list(String domain) {
        return list(ListContactsParams.builder().domain(domain).build());
    }

    /**
     * List contacts. DOMAIN-FIRST: {@code domain} is required on the flat
     * {@code GET /contacts} list (names the pool); pass {@code audienceId} to
     * use the nested list instead. {@code segmentId} works on both.
     */
    public SendDartResponse list(ListContactsParams params) {
        Query q = new Query();
        if (params.getDomain() != null && params.getAudienceId() == null) q.add("domain", params.getDomain());
        q.add("limit", params.getLimit());
        q.add("after", params.getAfter());
        q.add("before", params.getBefore());
        q.add("segment_id", params.getSegmentId());
        String base = params.getAudienceId() != null
                ? "/audiences/" + api.pathSegment(params.getAudienceId()) + "/contacts"
                : "/contacts";
        return api.request("GET", base + q);
    }

    /**
     * Bulk-import contacts from a list (upsert by email; max 10,000 per call).
     * Domain-first: {@code domain} uses the flat {@code POST /contacts/batch},
     * {@code audienceId} uses {@code POST /audiences/:id/contacts/batch}.
     */
    public SendDartResponse batch(BatchContactsRequest request) {
        Query q = new Query().add("on_conflict", request.getOnConflict());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("contacts", request.getContacts());
        if (request.getAudienceId() != null) {
            // The nested route derives its pool from the path; only the flat
            // route takes a domain.
            return api.request("POST", "/audiences/" + api.pathSegment(request.getAudienceId()) + "/contacts/batch" + q, body);
        }
        body.put("domain", request.getDomain());
        return api.request("POST", "/contacts/batch" + q, body);
    }

    /**
     * Bulk-import contacts from inline CSV text, or from a file already sent
     * to the presigned URL from {@link #createImportUpload(String, String, long)}
     * (upsert by email; non-builtin columns auto-registered as custom
     * properties unless {@code createProperties(false)}). The answer adds
     * {@code bad_rows} (the first skipped rows, at most 20, each
     * {@code { row, reason }}) and {@code duplicate_rows} (rows that repeated an
     * email from an earlier row) to the usual counters.
     * {@code POST /audiences/:id/contacts/import}
     */
    public SendDartResponse importCsv(ImportContactsRequest request) {
        Query q = new Query().add("on_conflict", request.getOnConflict())
                             .add("segment_id", request.getSegmentId());
        if (Boolean.FALSE.equals(request.getCreateProperties())) q.add("create_properties", "false");
        Map<String, Object> body = new LinkedHashMap<>();
        if (request.getStorageKey() != null) {
            body.put("storage_key", request.getStorageKey());
        } else {
            body.put("csv", request.getCsv());
            if (request.getFileName() != null) body.put("file_name", request.getFileName());
        }
        if (request.getMapping() != null) body.put("mapping", request.getMapping());
        return api.request("POST", "/audiences/" + api.pathSegment(request.getAudienceId()) + "/contacts/import" + q, body);
    }

    /**
     * Mint a presigned direct-upload URL for a CSV too large to inline
     * (max 256 MB). PUT the file to the returned {@code upload_url}, then pass
     * the returned {@code storage_key} to
     * {@link #importCsv(ImportContactsRequest)}.
     *
     * <p>The {@code upload_url} is itself a credential — do not log it.
     * {@code POST /audiences/:id/contacts/import/upload}
     *
     * @param filename must end in {@code .csv}
     * @param size     the file size in bytes; must be greater than zero
     */
    public SendDartResponse createImportUpload(String audienceId, String filename, long size) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("filename", filename);
        body.put("size", size);
        return api.request("POST", "/audiences/" + api.pathSegment(audienceId) + "/contacts/import/upload", body);
    }

    /**
     * Check an uploaded CSV before importing it — nothing is written. Pass the
     * {@code storage_key} from {@link #createImportUpload(String, String, long)}
     * after the PUT. Answers {@code object: 'contact_import_preview'} with
     * {@code file_name}, {@code size_bytes}, {@code has_header},
     * {@code columns}, {@code property_keys}, {@code source_rows},
     * {@code valid_rows}, {@code unique_contacts}, {@code duplicate_rows},
     * {@code invalid_rows}, {@code existing_contacts}, {@code new_contacts},
     * {@code sample} (up to 20 parsed contacts), {@code warnings},
     * {@code header_row} (the first row's cells), {@code header_is_data}
     * (true when that row holds an address, so it is data, not a header) and
     * {@code mapping} (what each header is read as).
     * {@code POST /audiences/:id/contacts/import/preview}
     */
    public SendDartResponse previewImport(String audienceId, String storageKey) {
        return previewImport(audienceId, storageKey, null);
    }

    /**
     * {@link #previewImport(String, String)} with a header {@code mapping}
     * (CSV header &rarr; {@code email}, {@code first_name}, {@code last_name},
     * {@code unsubscribed}, {@code ignore} or a property key), to check it
     * before {@link #importCsv(ImportContactsRequest)} uses it.
     */
    public SendDartResponse previewImport(String audienceId, String storageKey, Map<String, String> mapping) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("storage_key", storageKey);
        if (mapping != null) body.put("mapping", new LinkedHashMap<>(mapping));
        return api.request("POST", "/audiences/" + api.pathSegment(audienceId) + "/contacts/import/preview", body);
    }

    /**
     * Update a contact. Returns the slim ack. On the flat API, set
     * {@code domain} on the builder when the id is an EMAIL.
     */
    public SendDartResponse update(UpdateContactRequest request) {
        if (request.getAudienceId() != null) {
            return api.request("PATCH",
                    "/audiences/" + api.pathSegment(request.getAudienceId()) + "/contacts/" + api.pathSegment(request.getId()),
                    request.toMap());
        }
        Map<String, Object> body = new LinkedHashMap<>(request.toMap());
        if (request.getDomain() != null) body.put("domain", request.getDomain());
        return api.request("PATCH", "/contacts/" + api.pathSegment(request.getId()), body);
    }

    /** Delete a contact by id. {@code DELETE /contacts/:id} */
    public SendDartResponse remove(String id) {
        return api.request("DELETE", "/contacts/" + api.pathSegment(id));
    }

    /** Delete a contact by id or EMAIL + domain. {@code DELETE /contacts/:id?domain=} */
    public SendDartResponse remove(String id, String domain) {
        Query q = new Query().add("domain", domain);
        return api.request("DELETE", "/contacts/" + api.pathSegment(id) + q);
    }

    /** Delete a contact via the nested API. {@code DELETE /audiences/:audienceId/contacts/:id} */
    public SendDartResponse removeByAudience(String audienceId, String id) {
        return api.request("DELETE", "/audiences/" + api.pathSegment(audienceId) + "/contacts/" + api.pathSegment(id));
    }

    /** Add a contact to a segment. {@code POST /contacts/:id/segments/:segmentId} */
    public SendDartResponse addToSegment(String id, String segmentId) {
        return api.request("POST", "/contacts/" + api.pathSegment(id) + "/segments/" + api.pathSegment(segmentId));
    }

    /**
     * {@link #addToSegment(String, String)} for a contact addressed by email that
     * is a contact on several domains: {@code domain} says which one
     * ({@code null} sends none). {@code POST /contacts/:id/segments/:segmentId?domain=}
     */
    public SendDartResponse addToSegment(String id, String segmentId, String domain) {
        return api.request("POST", withDomain("/contacts/" + api.pathSegment(id) + "/segments/" + api.pathSegment(segmentId), domain));
    }

    /** Remove a contact from a segment. {@code DELETE /contacts/:id/segments/:segmentId} */
    public SendDartResponse removeFromSegment(String id, String segmentId) {
        return api.request("DELETE", "/contacts/" + api.pathSegment(id) + "/segments/" + api.pathSegment(segmentId));
    }

    /**
     * {@link #removeFromSegment(String, String)} for a contact addressed by email
     * on several domains: {@code domain} says which one.
     * {@code DELETE /contacts/:id/segments/:segmentId?domain=}
     */
    public SendDartResponse removeFromSegment(String id, String segmentId, String domain) {
        return api.request("DELETE", withDomain("/contacts/" + api.pathSegment(id) + "/segments/" + api.pathSegment(segmentId), domain));
    }

    /**
     * List the segments a contact belongs to. Items carry only
     * {@code id} / {@code name} / {@code created_at}, not the full segment
     * object. With no pagination params the route skips paging and answers with
     * the whole set — but still no more than <strong>1,000</strong> rows, and
     * {@code has_more} goes true when that ceiling bites, so keep paging with
     * {@code after} rather than assuming one call saw everything.
     * {@code GET /contacts/:id/segments}
     */
    public SendDartResponse listSegments(String id) { return listSegments(id, null); }

    public SendDartResponse listSegments(String id, ListParams params) {
        return api.request("GET", "/contacts/" + api.pathSegment(id) + "/segments" + paginate(params));
    }

    /**
     * {@link #listSegments(String, ListParams)} for a contact addressed by email
     * on several domains: {@code domain} says which one.
     * {@code GET /contacts/:id/segments?domain=}
     */
    public SendDartResponse listSegments(String id, ListParams params, String domain) {
        return api.request("GET", withDomain("/contacts/" + api.pathSegment(id) + "/segments" + paginate(params), domain));
    }

    /** Get a contact's topic subscriptions. {@code GET /contacts/:id/topics} */
    public SendDartResponse getTopics(String id) { return getTopics(id, null); }

    public SendDartResponse getTopics(String id, ListParams params) {
        return api.request("GET", "/contacts/" + api.pathSegment(id) + "/topics" + paginate(params));
    }

    /**
     * {@link #getTopics(String, ListParams)} for a contact addressed by email,
     * pinned to one domain's record. {@code GET /contacts/:id/topics?domain=}
     */
    public SendDartResponse getTopics(String id, ListParams params, String domain) {
        return api.request("GET", withDomain("/contacts/" + api.pathSegment(id) + "/topics" + paginate(params), domain));
    }

    /** {@code ?domain=} (or {@code &domain=}) on a path; a null or empty domain adds nothing. */
    private static String withDomain(String path, String domain) {
        if (domain == null || domain.isEmpty()) return path;
        return path + (path.contains("?") ? "&" : "?") + "domain=" + Urls.encode(domain);
    }

    /**
     * Update a contact's topic subscriptions; pin a contact addressed by email
     * with {@code UpdateContactTopicsRequest.Builder#domain}. {@code PATCH /contacts/:id/topics}
     */
    public SendDartResponse updateTopics(String id, UpdateContactTopicsRequest request) {
        return api.request("PATCH", "/contacts/" + api.pathSegment(id) + "/topics", request);
    }
}
