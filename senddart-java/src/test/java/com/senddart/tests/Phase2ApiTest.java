package com.senddart.tests;

import com.senddart.SendDart;
import com.senddart.SendDartException;
import com.senddart.SendDartResponse;
import com.senddart.requests.BatchAddSuppressionsRequest;
import com.senddart.requests.BatchRemoveSuppressionsRequest;
import com.senddart.requests.CreateApiKeyRequest;
import com.senddart.requests.CreateSuppressionRequest;
import com.senddart.requests.EmailMetricsParams;
import com.senddart.requests.ImportContactsRequest;
import com.senddart.requests.ListAutomationRunsParams;
import com.senddart.requests.ListCampaignRecipientsParams;
import com.senddart.requests.ListEmailsParams;
import com.senddart.requests.ListReceivedEmailsParams;
import com.senddart.requests.ListSuppressionsParams;
import com.senddart.requests.ListTemplatesParams;
import com.senddart.requests.ListWebhookEventsParams;
import com.senddart.requests.UpdateApiKeyRequest;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Phase-2 (1.1.0) additions outside inboxes: email metrics + share,
 * suppressions, API-key lifecycle, usage, event get, campaign recipients and
 * clicked links, run cancel, webhook events, and the new list filters.
 */
public final class Phase2ApiTest {
    public static void run() {
        Check.suite("Phase2ApiTest");
        StubTransport t = new StubTransport();
        SendDart mb = new SendDart("mb_test_key", "https://api.test", t);

        // --- emails: metrics ---
        t.respond(200, "{\"object\":\"list\",\"start_date\":\"2026-11-01\",\"end_date\":\"2026-11-07\","
                + "\"dimensions\":[\"period\"],\"data\":[{\"period\":\"2026-11-01\",\"sent\":5,\"delivered\":4,"
                + "\"delivery_delayed\":0,\"opened\":2,\"clicked\":1,\"bounced\":1,\"complained\":0,\"failed\":0}]}");
        SendDartResponse metrics = mb.emails().metrics(EmailMetricsParams.builder()
                .startDate("2026-11-01").endDate("2026-11-07")
                .dimensions(EmailMetricsParams.DIMENSION_PERIOD, EmailMetricsParams.DIMENSION_DOMAIN)
                .domainId("d_1", "d_2").campaignId("c_1").build());
        Check.eq("metrics method", "GET", t.lastMethod);
        Check.eq("metrics url", "https://api.test/emails/metrics?start_date=2026-11-01&end_date=2026-11-07"
                + "&dimensions=period%2Cdomain&domain_id=d_1%2Cd_2&campaign_id=c_1", t.lastUrl);
        Check.eq("metrics row sent", Integer.valueOf(5), metrics.getInt("data.0.sent"));
        Check.eq("metrics row period", "2026-11-01", metrics.getString("data.0.period"));
        Check.eq("metrics start_date", "2026-11-01", metrics.getString("start_date"));
        mb.emails().metrics();
        Check.eq("metrics default url", "https://api.test/emails/metrics", t.lastUrl);

        // --- emails: share ---
        t.respond(200, "{\"object\":\"email_share\",\"email_id\":\"em_1\",\"url\":\"https://x/s/abc\","
                + "\"expires_at\":\"2026-11-23T00:00:00.000Z\"}");
        SendDartResponse share = mb.emails().share("em_1");
        Check.eq("share method", "POST", t.lastMethod);
        Check.eq("share url", "https://api.test/emails/em_1/share", t.lastUrl);
        Check.isNull("share has no body", t.lastBody);
        Check.eq("share object", "email_share", share.getString("object"));
        Check.eq("share link", "https://x/s/abc", share.getString("url"));

        // --- emails.list: statuses / api_key_id / query ---
        t.respond(200, "{\"object\":\"list\",\"has_more\":false,\"data\":[]}");
        mb.emails().list(ListEmailsParams.builder()
                .statuses("bounced", "delivery_delayed").apiKeyId("42").query("acme").build());
        Check.eq("emails list new filters url",
                "https://api.test/emails?statuses=bounced%2Cdelivery_delayed&api_key_id=42&query=acme", t.lastUrl);

        // --- receiving list: search / query / created window ---
        mb.emails().receiving().list(ListReceivedEmailsParams.builder()
                .search("invoice").createdAfter("2026-11-01T00:00:00Z").createdBefore("2026-11-02T00:00:00Z").build());
        Check.eq("receiving list filters url", "https://api.test/emails/receiving?search=invoice"
                + "&created_after=2026-11-01T00%3A00%3A00Z&created_before=2026-11-02T00%3A00%3A00Z", t.lastUrl);
        mb.emails().receiving().list(ListReceivedEmailsParams.builder().query("refund").build());
        Check.eq("receiving list query alias url", "https://api.test/emails/receiving?query=refund", t.lastUrl);

        // --- suppressions ---
        String sup = "{\"object\":\"suppression\",\"id\":\"17\",\"email\":\"a@b.com\",\"origin\":\"manual\","
                + "\"domain\":null,\"created_at\":\"2026-11-21T00:00:00.000Z\"}";
        t.respond(201, sup);
        SendDartResponse created = mb.suppressions().create(CreateSuppressionRequest.builder().email("a@b.com").build());
        Check.eq("suppression create method", "POST", t.lastMethod);
        Check.eq("suppression create url", "https://api.test/suppressions", t.lastUrl);
        Check.eq("suppression create body", "{\"email\":\"a@b.com\"}", t.lastBody);
        Check.eq("suppression id is text", "17", created.getString("id"));
        Check.isNull("suppression account-wide domain", created.get("domain"));
        Check.eq("suppression create status", 201, created.statusCode());
        t.respond(200, "{\"object\":\"list\",\"has_more\":true,\"data\":[" + sup + "]}");
        SendDartResponse sl = mb.suppressions().list(ListSuppressionsParams.builder().limit(10).after("20")
                .origin(ListSuppressionsParams.ORIGIN_BOUNCE).search("acme")
                .createdAfter("2026-11-01").createdBefore("2026-11-30").build());
        Check.eq("suppression list url", "https://api.test/suppressions?limit=10&after=20&origin=bounce"
                + "&search=acme&created_after=2026-11-01&created_before=2026-11-30", t.lastUrl);
        Check.eq("suppression list has_more", Boolean.TRUE, sl.getBoolean("has_more"));
        Check.eq("suppression list row origin", "manual", sl.getString("data.0.origin"));
        mb.suppressions().list();
        Check.eq("suppression list bare url", "https://api.test/suppressions", t.lastUrl);
        t.respond(200, sup);
        mb.suppressions().get("a@b.com");
        Check.eq("suppression get by email url", "https://api.test/suppressions/a%40b.com", t.lastUrl);
        mb.suppressions().get("17");
        Check.eq("suppression get by id url", "https://api.test/suppressions/17", t.lastUrl);
        t.respond(200, "{\"object\":\"suppression\",\"id\":\"17\",\"email\":\"a@b.com\",\"deleted\":true}");
        SendDartResponse del = mb.suppressions().remove("17");
        Check.eq("suppression remove method", "DELETE", t.lastMethod);
        Check.eq("suppression remove url", "https://api.test/suppressions/17", t.lastUrl);
        Check.eq("suppression remove deleted", Boolean.TRUE, del.getBoolean("deleted"));
        t.respond(200, "{\"object\":\"list\",\"data\":[" + sup + "],"
                + "\"skipped\":[{\"email\":\"bad\",\"reason\":\"invalid\"},{\"email\":\"c@d.com\",\"reason\":\"already_listed\"}]}");
        SendDartResponse ba = mb.suppressions().batchAdd(BatchAddSuppressionsRequest.builder()
                .emails("a@b.com", "bad", "c@d.com").build());
        Check.eq("batch add url", "https://api.test/suppressions/batch/add", t.lastUrl);
        Check.eq("batch add body", "{\"emails\":[\"a@b.com\",\"bad\",\"c@d.com\"]}", t.lastBody);
        Check.eq("batch add skipped reason", "already_listed", ba.getString("skipped.1.reason"));
        t.respond(200, "{\"object\":\"list\",\"data\":[" + sup + "]}");
        SendDartResponse br = mb.suppressions().batchRemove(BatchRemoveSuppressionsRequest.builder()
                .ids("17").emails("x@y.com").build());
        Check.eq("batch remove url", "https://api.test/suppressions/batch/remove", t.lastUrl);
        Check.eq("batch remove body", "{\"ids\":[\"17\"],\"emails\":[\"x@y.com\"]}", t.lastBody);
        Check.eq("batch remove row", "a@b.com", br.getString("data.0.email"));

        // --- api keys: create / update / remove ---
        t.respond(201, "{\"id\":\"9\",\"object\":\"api_key\",\"token\":\"mb_full_secret\",\"domain_id\":\"d_1\",\"domain_ids\":[\"d_1\"]}");
        SendDartResponse key = mb.apiKeys().create(CreateApiKeyRequest.builder().name("CI")
                .permission(CreateApiKeyRequest.PERMISSION_SENDING_ACCESS).domainIds("d_1").build());
        Check.eq("api key create method", "POST", t.lastMethod);
        Check.eq("api key create url", "https://api.test/api-keys", t.lastUrl);
        Check.eq("api key create body",
                "{\"name\":\"CI\",\"permission\":\"sending_access\",\"domain_ids\":[\"d_1\"]}", t.lastBody);
        Check.eq("api key create token", "mb_full_secret", key.getString("token"));
        t.respond(200, "{\"id\":\"9\",\"object\":\"api_key\",\"name\":\"CI 2\",\"permission\":\"full_access\","
                + "\"domain_id\":null,\"domain_ids\":null,\"total_uses\":0,\"created_by\":null}");
        SendDartResponse upd = mb.apiKeys().update("9", UpdateApiKeyRequest.builder()
                .name("CI 2").permission("full_access").clearDomainIds().build());
        Check.eq("api key update method", "PATCH", t.lastMethod);
        Check.eq("api key update url", "https://api.test/api-keys/9", t.lastUrl);
        Check.eq("api key update body",
                "{\"name\":\"CI 2\",\"permission\":\"full_access\",\"domain_ids\":null}", t.lastBody);
        Check.eq("api key update permission", "full_access", upd.getString("permission"));
        t.respond(200, "{\"object\":\"api_key\",\"id\":\"9\",\"deleted\":true}");
        SendDartResponse rv = mb.apiKeys().remove("9");
        Check.eq("api key remove method", "DELETE", t.lastMethod);
        Check.eq("api key remove url", "https://api.test/api-keys/9", t.lastUrl);
        Check.eq("api key remove deleted", Boolean.TRUE, rv.getBoolean("deleted"));
        t.respond(401, "{\"statusCode\":401,\"name\":\"restricted_api_key\","
                + "\"message\":\"This API key is restricted to only send emails.\"}");
        try {
            mb.apiKeys().create(CreateApiKeyRequest.builder().name("x").build());
            Check.isTrue("restricted_api_key throws", false);
        } catch (SendDartException e) {
            Check.eq("restricted_api_key status", 401, e.getStatusCode());
            Check.eq("restricted_api_key name", "restricted_api_key", e.getName());
        }

        // --- usage ---
        t.respond(200, "{\"object\":\"usage\",\"transactional\":{\"plan\":{\"id\":\"pro\",\"name\":\"Pro\"},"
                + "\"monthly\":{\"used\":10,\"limit\":50000,\"received\":3},\"daily\":{\"used\":1,\"limit\":null,\"received\":0},"
                + "\"webhook_endpoints\":null},\"marketing\":{\"plan\":{\"id\":\"free\",\"name\":\"Free\"},"
                + "\"contacts\":{\"used\":5,\"limit\":1000},\"segments\":{\"used\":0,\"limit\":null},\"broadcasts\":\"unlimited\"},"
                + "\"team\":{\"ai_credits\":{\"used\":0,\"limit\":10},\"automation_runs\":{\"used\":0,\"limit\":100},"
                + "\"domains\":{\"used\":1,\"limit\":5},\"inboxes\":{\"used\":1,\"limit\":3},\"retention_days\":30}}");
        SendDartResponse usage = mb.usage().get();
        Check.eq("usage method", "GET", t.lastMethod);
        Check.eq("usage url", "https://api.test/usage", t.lastUrl);
        Check.eq("usage monthly limit", Integer.valueOf(50000), usage.getInt("transactional.monthly.limit"));
        Check.isNull("usage null limit = unlimited", usage.get("transactional.daily.limit"));
        Check.eq("usage broadcasts", "unlimited", usage.getString("marketing.broadcasts"));
        Check.eq("usage retention", Integer.valueOf(30), usage.getInt("team.retention_days"));

        // --- events: get by id or name ---
        t.respond(200, "{\"object\":\"event\",\"id\":\"ev_1\",\"name\":\"signup.completed\",\"schema\":null,"
                + "\"created_at\":\"2026-11-01T00:00:00.000Z\",\"updated_at\":\"2026-11-02T00:00:00.000Z\"}");
        SendDartResponse ev = mb.events().get("signup.completed");
        Check.eq("event get method", "GET", t.lastMethod);
        Check.eq("event get by name url", "https://api.test/events/signup.completed", t.lastUrl);
        Check.eq("event get name", "signup.completed", ev.getString("name"));

        // --- campaigns: recipients + clicked links ---
        t.respond(200, "{\"object\":\"list\",\"has_more\":true,\"data\":[{\"object\":\"campaign_recipient\",\"id\":\"301\","
                + "\"email\":\"a@b.com\",\"contact_id\":null,\"status\":\"opened\",\"sent_at\":\"2026-11-01T00:00:00.000Z\","
                + "\"opened_at\":\"2026-11-01T01:00:00.000Z\",\"clicked_at\":null,\"open_count\":2,\"click_count\":0}]}");
        SendDartResponse rec = mb.campaigns().recipients("cmp_1", ListCampaignRecipientsParams.builder()
                .type("opened").limit(50).after("300").build());
        Check.eq("recipients url", "https://api.test/campaigns/cmp_1/recipients?type=opened&limit=50&after=300", t.lastUrl);
        Check.eq("recipients row object", "campaign_recipient", rec.getString("data.0.object"));
        Check.eq("recipients open_count", Integer.valueOf(2), rec.getInt("data.0.open_count"));
        mb.campaigns().recipients("cmp_1");
        Check.eq("recipients bare url", "https://api.test/campaigns/cmp_1/recipients", t.lastUrl);
        t.respond(200, "{\"object\":\"list\",\"data\":[{\"object\":\"campaign_link\",\"url\":\"https://acme.com\",\"clicks\":7}]}");
        SendDartResponse links = mb.campaigns().clickedLinks("cmp_1");
        Check.eq("clicked links url", "https://api.test/campaigns/cmp_1/clicked-links", t.lastUrl);
        Check.eq("clicked links clicks", Integer.valueOf(7), links.getInt("data.0.clicks"));
        mb.campaigns().clickedLinks("cmp_1", 10);
        Check.eq("clicked links limit url", "https://api.test/campaigns/cmp_1/clicked-links?limit=10", t.lastUrl);
        t.respond(200, "{\"object\":\"campaign\",\"id\":\"cmp_1\",\"updated_at\":\"2026-11-02T00:00:00.000Z\"}");
        Check.eq("campaign updated_at", "2026-11-02T00:00:00.000Z", mb.campaigns().get("cmp_1").getString("updated_at"));

        // --- automations: cancel a run + runs filters + draining ---
        t.respond(200, "{\"object\":\"automation_run\",\"id\":\"run_1\",\"automation_id\":\"auto_1\","
                + "\"status\":\"cancelled\",\"cancelled\":true}");
        SendDartResponse cr = mb.automations().cancelRun("auto_1", "run_1");
        Check.eq("cancel run method", "POST", t.lastMethod);
        Check.eq("cancel run url", "https://api.test/automations/auto_1/runs/run_1/cancel", t.lastUrl);
        Check.isNull("cancel run has no body", t.lastBody);
        Check.eq("cancel run status", "cancelled", cr.getString("status"));
        Check.eq("cancel run flag", Boolean.TRUE, cr.getBoolean("cancelled"));
        t.respond(200, "{\"object\":\"list\",\"has_more\":false,\"data\":[]}");
        mb.automations().runs("auto_1", ListAutomationRunsParams.builder().status("failed", "cancelled")
                .createdAfter("2026-11-01").createdBefore("2026-11-02T00:00:00Z").build());
        Check.eq("runs filter url", "https://api.test/automations/auto_1/runs?status=failed%2Ccancelled"
                + "&created_after=2026-11-01&created_before=2026-11-02T00%3A00%3A00Z", t.lastUrl);
        t.respond(200, "{\"object\":\"list\",\"has_more\":false,\"data\":[{\"id\":\"auto_1\",\"status\":\"draining\"}]}");
        Check.eq("automation draining status", "draining", mb.automations().list().getString("data.0.status"));

        // --- webhook events ---
        String wev = "{\"object\":\"webhook_event\",\"id\":\"msg_1\",\"webhook_id\":\"5\",\"type\":\"email.bounced\","
                + "\"status\":\"failed\",\"attempts\":5,\"response_status\":500,\"error\":null,"
                + "\"created_at\":\"2026-11-01T00:00:00.000Z\",\"last_attempt_at\":\"2026-11-01T02:00:00.000Z\"";
        t.respond(200, "{\"object\":\"list\",\"has_more\":false,\"data\":[" + wev + "}]}");
        SendDartResponse evs = mb.webhooks().listEvents("5", ListWebhookEventsParams.builder().limit(5)
                .after("msg_0").status(ListWebhookEventsParams.STATUS_FAILED).type("email.bounced").build());
        Check.eq("webhook events url",
                "https://api.test/webhooks/5/events?limit=5&after=msg_0&status=failed&type=email.bounced", t.lastUrl);
        Check.eq("webhook event status", "failed", evs.getString("data.0.status"));
        mb.webhooks().listEvents("5");
        Check.eq("webhook events bare url", "https://api.test/webhooks/5/events", t.lastUrl);
        t.respond(200, wev + ",\"payload\":{\"type\":\"email.bounced\",\"created_at\":\"2026-11-01T00:00:00.000Z\","
                + "\"data\":{\"email_id\":\"em_1\"}}}");
        SendDartResponse one = mb.webhooks().getEvent("5", "msg_1");
        Check.eq("webhook event get url", "https://api.test/webhooks/5/events/msg_1", t.lastUrl);
        Check.eq("webhook event payload", "email.bounced", one.getString("payload.type"));
        Check.eq("webhook event payload data", "em_1", one.getString("payload.data.email_id"));
        t.respond(200, "{\"object\":\"list\",\"has_more\":false,\"data\":[{\"object\":\"webhook_event_attempt\","
                + "\"id\":\"88\",\"event_id\":\"msg_1\",\"attempt\":1,\"status\":\"failed\",\"response_status\":500,"
                + "\"error\":\"HTTP 500\",\"created_at\":\"2026-11-01T00:00:00.000Z\"}]}");
        SendDartResponse att = mb.webhooks().listEventAttempts("5", "msg_1");
        Check.eq("webhook attempts url", "https://api.test/webhooks/5/events/msg_1/attempts", t.lastUrl);
        Check.eq("webhook attempt number", Integer.valueOf(1), att.getInt("data.0.attempt"));
        t.respond(200, "{\"object\":\"webhook_event_replay\",\"id\":\"msg_1\",\"attempt\":{\"object\":\"webhook_event_attempt\","
                + "\"attempt\":6,\"status\":\"succeeded\"}," + "\"event\":" + wev + "}}");
        SendDartResponse rp = mb.webhooks().replayEvent("5", "msg_1");
        Check.eq("webhook replay method", "POST", t.lastMethod);
        Check.eq("webhook replay url", "https://api.test/webhooks/5/events/msg_1/replay", t.lastUrl);
        Check.eq("webhook replay attempt", "succeeded", rp.getString("attempt.status"));
        Check.eq("webhook replay event", "msg_1", rp.getString("event.id"));
        // A replay the endpoint did not take is a 422 webhook_delivery_failed,
        // the new attempt and the event in the error body.
        t.respond(422, "{\"statusCode\":422,\"name\":\"webhook_delivery_failed\",\"message\":\"The endpoint timed out. "
                + "The replay was not delivered.\",\"object\":\"webhook_event_replay\",\"id\":\"msg_1\",\"delivered\":false,"
                + "\"attempt\":{\"object\":\"webhook_event_attempt\",\"attempt\":7,\"status\":\"failed\",\"error\":\"timeout\"},"
                + "\"event\":" + wev + "}}");
        try {
            mb.webhooks().replayEvent("5", "msg_1");
            Check.isTrue("failed replay throws", false);
        } catch (SendDartException e) {
            Check.eq("failed replay name", "webhook_delivery_failed", e.getName());
            Check.eq("failed replay status", 422, e.getStatusCode());
            Check.eq("failed replay attempt error", "timeout", e.get("attempt.error"));
        }

        // --- templates: folder filter + new fields ---
        t.respond(200, "{\"object\":\"list\",\"has_more\":false,\"data\":[{\"id\":\"t_1\",\"folder_id\":\"f_1\"}]}");
        SendDartResponse tl = mb.templates().list(ListTemplatesParams.builder().folderId("f_1").limit(5).build());
        Check.eq("templates folder url", "https://api.test/templates?limit=5&folder_id=f_1", t.lastUrl);
        Check.eq("templates row folder_id", "f_1", tl.getString("data.0.folder_id"));
        mb.templates().list(ListTemplatesParams.builder().folderId(ListTemplatesParams.FOLDER_ROOT).build());
        Check.eq("templates root url", "https://api.test/templates?folder_id=root", t.lastUrl);
        mb.templates().list(ListTemplatesParams.builder().folderId("f_1").search("order receipt")
                .status(ListTemplatesParams.STATUS_PUBLISHED).build());
        Check.eq("templates search + status url",
                "https://api.test/templates?folder_id=f_1&search=order%20receipt&status=published", t.lastUrl);
        mb.templates().list(ListTemplatesParams.builder().status(ListTemplatesParams.STATUS_DRAFT).build());
        Check.eq("templates status-only url", "https://api.test/templates?status=draft", t.lastUrl);
        t.respond(200, "{\"object\":\"template\",\"id\":\"t_1\",\"folder_id\":null,\"created_by\":\"a@b.com\"}");
        Check.eq("template created_by", "a@b.com", mb.templates().get("t_1").getString("created_by"));

        // --- contacts import + preview: mapping ---
        t.respond(200, "{\"object\":\"contact_import_preview\",\"header_row\":[\"E-mail\",\"Plan\"],"
                + "\"header_is_data\":false,\"mapping\":{\"E-mail\":\"email\",\"Plan\":\"plan\"}}");
        Map<String, String> mapping = new LinkedHashMap<>();
        mapping.put("E-mail", "email");
        mapping.put("Plan", "plan");
        SendDartResponse pv = mb.contacts().previewImport("aud_1", "uploads/k", mapping);
        Check.eq("preview mapping body",
                "{\"storage_key\":\"uploads/k\",\"mapping\":{\"E-mail\":\"email\",\"Plan\":\"plan\"}}", t.lastBody);
        Check.eq("preview header_row", "E-mail", pv.getString("header_row.0"));
        Check.eq("preview header_is_data", Boolean.FALSE, pv.getBoolean("header_is_data"));
        Check.eq("preview mapping echo", "plan", pv.getString("mapping.Plan"));
        t.respond(200, "{\"object\":\"contact_import\"}");
        mb.contacts().importCsv(ImportContactsRequest.builder().audienceId("aud_1").storageKey("uploads/k")
                .mapping("E-mail", "email").mapping("Junk", "ignore").build());
        Check.eq("import mapping body",
                "{\"storage_key\":\"uploads/k\",\"mapping\":{\"E-mail\":\"email\",\"Junk\":\"ignore\"}}", t.lastBody);
    }
}
