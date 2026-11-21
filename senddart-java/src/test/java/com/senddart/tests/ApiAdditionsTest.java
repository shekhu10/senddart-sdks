package com.senddart.tests;

import com.senddart.SendDart;
import com.senddart.SendDartException;
import com.senddart.SendDartResponse;
import com.senddart.requests.ListEmailsParams;
import com.senddart.requests.SegmentMoveRequest;
import com.senddart.requests.UpdateAutomationRequest;

/**
 * 1.1.0 additions outside campaigns: automations duplicate + on_waiting,
 * segment moves, import preview, received-email read state, account, the new
 * emails-list filters, and the new list-row fields.
 */
public final class ApiAdditionsTest {
    public static void run() {
        Check.suite("ApiAdditionsTest");
        StubTransport t = new StubTransport();
        SendDart mb = new SendDart("mb_test_key", "https://api.test", t);

        // --- automations: duplicate answers the full (disabled) automation ---
        t.respond(201, "{\"object\":\"automation\",\"id\":\"auto_2\",\"name\":\"Welcome (copy)\",\"status\":\"disabled\"}");
        SendDartResponse dup = mb.automations().duplicate("auto_1");
        Check.eq("automation duplicate method", "POST", t.lastMethod);
        Check.eq("automation duplicate url", "https://api.test/automations/auto_1/duplicate", t.lastUrl);
        Check.isNull("automation duplicate has no body", t.lastBody);
        Check.eq("automation duplicate status", "disabled", dup.getString("status"));
        Check.eq("automation duplicate id", "auto_2", dup.getString("id"));

        // --- automations: list rows carry `runs` ---
        t.respond(200, "{\"object\":\"list\",\"has_more\":false,\"data\":[{\"id\":\"auto_1\",\"runs\":17}]}");
        Check.eq("automation list row runs", Integer.valueOf(17), mb.automations().list().getInt("data.0.runs"));

        // --- automations: 409 waiting_enrollments, then repeat with on_waiting ---
        t.respond(409, "{\"statusCode\":409,\"name\":\"waiting_enrollments\","
                + "\"message\":\"3 contacts have been waiting since this automation was turned off.\","
                + "\"waiting\":3,\"oldest\":\"2026-11-19T08:00:00.000Z\"}");
        try {
            mb.automations().update("auto_1", UpdateAutomationRequest.builder().status("enabled").build());
            Check.isTrue("waiting_enrollments throws", false);
        } catch (SendDartException e) {
            Check.eq("waiting_enrollments status", 409, e.getStatusCode());
            Check.eq("waiting_enrollments name", "waiting_enrollments", e.getName());
            Check.eq("waiting_enrollments waiting", Integer.valueOf(3), e.getWaiting());
            Check.eq("waiting_enrollments oldest", "2026-11-19T08:00:00.000Z", e.getOldest());
        }
        t.respond(409, "{\"statusCode\":409,\"name\":\"waiting_enrollments\",\"message\":\"m\",\"waiting\":1,\"oldest\":null}");
        try {
            mb.automations().update("auto_1", UpdateAutomationRequest.builder().status("enabled").build());
        } catch (SendDartException e) {
            Check.isNull("waiting_enrollments null oldest", e.getOldest());
        }
        t.respond(200, "{\"object\":\"automation\",\"id\":\"auto_1\"}");
        mb.automations().update("auto_1", UpdateAutomationRequest.builder()
                .status("enabled").onWaiting(UpdateAutomationRequest.ON_WAITING_SKIP_WAITING).build());
        Check.eq("on_waiting body",
                "{\"status\":\"enabled\",\"on_waiting\":\"skip_waiting\"}", t.lastBody);
        Check.eq("on_waiting resume constant", "resume", UpdateAutomationRequest.ON_WAITING_RESUME);
        // Other errors carry no waiting extras.
        t.respond(422, "{\"statusCode\":422,\"name\":\"validation_error\",\"message\":\"bad\"}");
        try {
            mb.automations().get("auto_1");
        } catch (SendDartException e) {
            Check.isNull("no waiting on other errors", e.getWaiting());
            Check.isNull("no oldest on other errors", e.getOldest());
        }

        // --- segments: move (preview, then guarded move) ---
        t.respond(200, "{\"source_id\":\"seg_1\",\"destination_id\":\"seg_2\",\"source_name\":\"Trial\","
                + "\"destination_name\":\"Paid\",\"count\":42,\"preview\":true,\"moved\":0}");
        SendDartResponse preview = mb.segments().move("seg_1", SegmentMoveRequest.builder()
                .destinationId("seg_2").all().preview(true).build());
        Check.eq("segment move method", "POST", t.lastMethod);
        Check.eq("segment move url", "https://api.test/segments/seg_1/move", t.lastUrl);
        Check.eq("segment move preview body",
                "{\"destination_id\":\"seg_2\",\"all\":true,\"preview\":true}", t.lastBody);
        Check.eq("segment move preview count", Integer.valueOf(42), preview.getInt("count"));
        Check.eq("segment move preview flag", Boolean.TRUE, preview.getBoolean("preview"));
        mb.segments().move("seg_1", SegmentMoveRequest.builder()
                .destinationId("seg_2").all().expectedCount(42).build());
        Check.eq("segment move guarded body",
                "{\"destination_id\":\"seg_2\",\"all\":true,\"expected_count\":42}", t.lastBody);
        mb.segments().move("seg_1", SegmentMoveRequest.builder()
                .destinationId("seg_2").contactId("c_1").build());
        Check.eq("segment move one-contact body",
                "{\"destination_id\":\"seg_2\",\"contact_id\":\"c_1\"}", t.lastBody);
        Check.isTrue("segment move rejects contactId + all", throwsIllegalState(() ->
                SegmentMoveRequest.builder().destinationId("seg_2").contactId("c_1").all().build()));
        Check.isTrue("segment move requires contactId or all", throwsIllegalState(() ->
                SegmentMoveRequest.builder().destinationId("seg_2").build()));

        // --- contacts: import preview (read-only) ---
        t.respond(200, "{\"object\":\"contact_import_preview\",\"file_name\":\"c.csv\",\"size_bytes\":120,"
                + "\"has_header\":true,\"columns\":[\"email\",\"plan\"],\"property_keys\":[\"plan\"],"
                + "\"source_rows\":3,\"valid_rows\":2,\"unique_contacts\":2,\"duplicate_rows\":0,"
                + "\"invalid_rows\":1,\"existing_contacts\":1,\"new_contacts\":1,"
                + "\"sample\":[{\"email\":\"a@b.com\",\"properties\":{\"plan\":\"pro\"}}],\"warnings\":[]}");
        SendDartResponse pv = mb.contacts().previewImport("aud_1", "uploads/k_1");
        Check.eq("previewImport method", "POST", t.lastMethod);
        Check.eq("previewImport url", "https://api.test/audiences/aud_1/contacts/import/preview", t.lastUrl);
        Check.eq("previewImport body", "{\"storage_key\":\"uploads/k_1\"}", t.lastBody);
        Check.eq("previewImport object", "contact_import_preview", pv.getString("object"));
        Check.eq("previewImport new_contacts", Integer.valueOf(1), pv.getInt("new_contacts"));
        Check.eq("previewImport sample property", "pro", pv.getString("sample.0.properties.plan"));

        // --- received email: mark read / unread ---
        t.respond(200, "{\"object\":\"received_email\",\"id\":\"rcv_1\",\"read\":true,"
                + "\"read_at\":\"2026-11-21T10:00:00.000Z\"}");
        SendDartResponse rd = mb.emails().receiving().update("rcv_1", true);
        Check.eq("receiving update method", "PATCH", t.lastMethod);
        Check.eq("receiving update url", "https://api.test/emails/receiving/rcv_1", t.lastUrl);
        Check.eq("receiving update body", "{\"read\":true}", t.lastBody);
        Check.eq("receiving read", Boolean.TRUE, rd.getBoolean("read"));
        Check.eq("receiving read_at", "2026-11-21T10:00:00.000Z", rd.getString("read_at"));
        t.respond(200, "{\"object\":\"received_email\",\"id\":\"rcv_1\",\"read\":false,\"read_at\":null}");
        SendDartResponse unread = mb.emails().receiving().update("rcv_1", false);
        Check.eq("receiving unread body", "{\"read\":false}", t.lastBody);
        Check.isNull("receiving unread read_at", unread.get("read_at"));

        // --- account ---
        t.respond(200, "{\"id\":7,\"email\":\"me@acme.dev\",\"plan\":\"free\",\"stored_plan\":\"pro\","
                + "\"plan_expires_at\":\"2026-10-01T00:00:00.000Z\",\"account_status\":\"active\","
                + "\"timezone_name\":\"Europe/Berlin\",\"timezone_offset\":60,\"created_at\":\"2026-01-01T00:00:00.000Z\"}");
        SendDartResponse me = mb.account().get();
        Check.eq("account method", "GET", t.lastMethod);
        Check.eq("account url", "https://api.test/user", t.lastUrl);
        Check.eq("account id is numeric", Integer.valueOf(7), me.getInt("id"));
        Check.eq("account effective plan", "free", me.getString("plan"));
        Check.eq("account stored plan", "pro", me.getString("stored_plan"));
        Check.eq("account status", "active", me.getString("account_status"));
        Check.eq("account timezone offset", Integer.valueOf(60), me.getInt("timezone_offset"));

        // --- api keys: list rows carry total_uses + created_by ---
        t.respond(200, "{\"object\":\"list\",\"has_more\":false,\"data\":[{\"id\":\"k_1\","
                + "\"total_uses\":123,\"created_by\":null}]}");
        SendDartResponse keys = mb.apiKeys().list();
        Check.eq("apiKey total_uses", Integer.valueOf(123), keys.getInt("data.0.total_uses"));
        Check.isNull("apiKey created_by null", keys.get("data.0.created_by"));

        // --- emails list: engagement / campaign_scope / created_after / created_before ---
        t.respond(200, "{\"object\":\"list\",\"has_more\":false,\"data\":[]}");
        mb.emails().list(ListEmailsParams.builder()
                .limit(10)
                .engagement(ListEmailsParams.ENGAGEMENT_OPENED)
                .campaignScope(ListEmailsParams.CAMPAIGN_SCOPE_DIRECT)
                .createdAfter("2026-01-01T00:00:00Z")
                .createdBefore("2026-01-31T00:00:00Z")
                .build());
        Check.eq("emails list new filters url",
                "https://api.test/emails?limit=10&engagement=opened&campaign_scope=direct"
                        + "&created_after=2026-01-01T00%3A00%3A00Z&created_before=2026-01-31T00%3A00%3A00Z",
                t.lastUrl);
        mb.emails().list(ListEmailsParams.builder().engagement(ListEmailsParams.ENGAGEMENT_BOUNCED)
                .after("em_9").build());
        Check.eq("emails engagement keeps the cursor separate",
                "https://api.test/emails?after=em_9&engagement=bounced", t.lastUrl);
        Check.eq("engagement constants", "delivered,clicked,replied,complained",
                ListEmailsParams.ENGAGEMENT_DELIVERED + "," + ListEmailsParams.ENGAGEMENT_CLICKED + ","
                        + ListEmailsParams.ENGAGEMENT_REPLIED + "," + ListEmailsParams.ENGAGEMENT_COMPLAINED);
    }

    private static boolean throwsIllegalState(Runnable r) {
        try {
            r.run();
            return false;
        } catch (IllegalStateException e) {
            return true;
        }
    }

    public static void main(String[] args) {
        run();
        Check.finish();
    }
}
