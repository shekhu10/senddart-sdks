package com.senddart.tests;

import com.senddart.SendDart;
import com.senddart.SendDartException;
import com.senddart.SendDartResponse;
import com.senddart.requests.CampaignFollowupRequest;
import com.senddart.requests.UpdateCampaignRequest;

import java.util.Arrays;

/**
 * Campaign operations added in 1.1.0: duplicate, test send, save as template,
 * continue, bounced contacts, batches and managed follow-ups.
 */
public final class CampaignOpsTest {
    public static void run() {
        Check.suite("CampaignOpsTest");
        StubTransport t = new StubTransport();
        SendDart mb = new SendDart("mb_test_key", "https://api.test", t);

        // --- duplicate: POST, no body, 201 slim ref to the NEW draft ---
        t.respond(201, "{\"object\":\"campaign\",\"id\":\"cmp_2\",\"name\":\"Launch (copy)\"}");
        SendDartResponse dup = mb.campaigns().duplicate("cmp 1");
        Check.eq("duplicate method", "POST", t.lastMethod);
        Check.eq("duplicate url (id encoded)", "https://api.test/campaigns/cmp%201/duplicate", t.lastUrl);
        Check.isNull("duplicate sends no body", t.lastBody);
        Check.eq("duplicate status", 201, dup.statusCode());
        Check.eq("duplicate new id", "cmp_2", dup.getString("id"));
        Check.eq("duplicate object", "campaign", dup.getString("object"));

        // --- test send: list `to`, optional Idempotency-Key ---
        t.respond(200, "{\"object\":\"email\",\"id\":\"em_1\",\"to\":[\"a@x.com\",\"b@x.com\"]}");
        SendDartResponse ts = mb.campaigns().test("cmp_1", Arrays.asList("a@x.com", "b@x.com"));
        Check.eq("test method", "POST", t.lastMethod);
        Check.eq("test url", "https://api.test/campaigns/cmp_1/test", t.lastUrl);
        Check.eq("test body (list)", "{\"to\":[\"a@x.com\",\"b@x.com\"]}", t.lastBody);
        Check.isNull("test without key sends no Idempotency-Key", t.lastHeaders.get("Idempotency-Key"));
        Check.eq("test email id", "em_1", ts.getString("id"));
        Check.eq("test echoed recipients", "b@x.com", ts.getString("to.1"));
        mb.campaigns().test("cmp_1", Arrays.asList("a@x.com"), "test-op-1");
        Check.eq("test Idempotency-Key", "test-op-1", t.lastHeaders.get("Idempotency-Key"));
        mb.campaigns().test("cmp_1", "a@x.com, b@x.com");
        Check.eq("test body (comma string)", "{\"to\":\"a@x.com, b@x.com\"}", t.lastBody);
        mb.campaigns().test("cmp_1", "a@x.com", "test-op-2");
        Check.eq("test string + key", "test-op-2", t.lastHeaders.get("Idempotency-Key"));

        // --- save as template ---
        t.respond(201, "{\"object\":\"template\",\"id\":\"tpl_9\",\"name\":\"Launch\"}");
        SendDartResponse tpl = mb.campaigns().saveAsTemplate("cmp_1");
        Check.eq("saveAsTemplate url", "https://api.test/campaigns/cmp_1/template", t.lastUrl);
        Check.eq("saveAsTemplate method", "POST", t.lastMethod);
        Check.eq("saveAsTemplate template id", "tpl_9", tpl.getString("id"));
        Check.eq("saveAsTemplate object", "template", tpl.getString("object"));

        // --- continue (named continueSending: `continue` is a keyword) ---
        t.respond(200, "{\"id\":\"cmp_1\",\"status\":\"queued\",\"remaining\":1200}");
        SendDartResponse cont = mb.campaigns().continueSending("cmp_1");
        Check.eq("continue url", "https://api.test/campaigns/cmp_1/continue", t.lastUrl);
        Check.eq("continue method", "POST", t.lastMethod);
        Check.eq("continue status", "queued", cont.getString("status"));
        Check.isNull("continue without key sends no Idempotency-Key", t.lastHeaders.get("Idempotency-Key"));
        mb.campaigns().continueSending("cmp_1", "continue-op-1");
        Check.eq("continue key url", "https://api.test/campaigns/cmp_1/continue", t.lastUrl);
        Check.eq("continue Idempotency-Key", "continue-op-1", t.lastHeaders.get("Idempotency-Key"));
        Check.isNull("keyed continue still sends no body", t.lastBody);

        // --- send / sendBatch: optional Idempotency-Key, same bodies as before ---
        t.respond(200, "{\"id\":\"cmp_1\",\"status\":\"queued\"}");
        mb.campaigns().send("cmp_1", null, null, "send-op-1");
        Check.eq("keyed send url", "https://api.test/campaigns/cmp_1/send", t.lastUrl);
        Check.eq("keyed send body", "{}", t.lastBody);
        Check.eq("send Idempotency-Key", "send-op-1", t.lastHeaders.get("Idempotency-Key"));
        mb.campaigns().send("cmp_1", "2026-12-01T09:00:00Z", "Europe/London", "send-op-2");
        Check.eq("keyed scheduled send body",
                "{\"scheduled_at\":\"2026-12-01T09:00:00Z\",\"schedule_timezone\":\"Europe/London\"}", t.lastBody);
        Check.eq("scheduled send Idempotency-Key", "send-op-2", t.lastHeaders.get("Idempotency-Key"));
        mb.campaigns().sendBatch("cmp_1", 500, null, null, "batch-op-3");
        Check.eq("keyed sendBatch body", "{\"recipient_limit\":500}", t.lastBody);
        Check.eq("sendBatch Idempotency-Key", "batch-op-3", t.lastHeaders.get("Idempotency-Key"));
        mb.campaigns().send("cmp_1");
        Check.isNull("send without key sends no Idempotency-Key", t.lastHeaders.get("Idempotency-Key"));
        mb.campaigns().send("cmp_1", "2026-12-01T09:00:00Z", "Europe/London");
        Check.isNull("scheduled send without key sends no Idempotency-Key", t.lastHeaders.get("Idempotency-Key"));
        mb.campaigns().sendBatch("cmp_1", 500);
        Check.isNull("sendBatch without key sends no Idempotency-Key", t.lastHeaders.get("Idempotency-Key"));
        Check.eq("continue remaining", Integer.valueOf(1200), cont.getInt("remaining"));
        t.respond(409, "{\"statusCode\":409,\"name\":\"validation_error\",\"message\":\"Campaign is not paused.\"}");
        try {
            mb.campaigns().continueSending("cmp_1");
            Check.isTrue("continue on a non-paused campaign throws", false);
        } catch (SendDartException e) {
            Check.eq("continue 409 status", 409, e.getStatusCode());
            Check.eq("continue 409 name", "validation_error", e.getName());
        }

        // --- bounced contacts: review then remove by version ---
        String version = "ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12ab12";
        t.respond(200, "{\"count\":2,\"sample\":[\"x@b.com\",\"y@b.com\"],\"version\":\"" + version + "\"}");
        SendDartResponse bounced = mb.campaigns().bouncedContacts("cmp_1");
        Check.eq("bouncedContacts method", "GET", t.lastMethod);
        Check.eq("bouncedContacts url", "https://api.test/campaigns/cmp_1/bounced-contacts", t.lastUrl);
        Check.eq("bouncedContacts count", Integer.valueOf(2), bounced.getInt("count"));
        Check.eq("bouncedContacts sample", "y@b.com", bounced.getString("sample.1"));
        t.respond(200, "{\"removed\":2}");
        SendDartResponse removed = mb.campaigns().removeBouncedContacts("cmp_1", bounced.getString("version"));
        Check.eq("removeBouncedContacts method", "POST", t.lastMethod);
        Check.eq("removeBouncedContacts url", "https://api.test/campaigns/cmp_1/bounced-contacts", t.lastUrl);
        Check.eq("removeBouncedContacts body", "{\"version\":\"" + version + "\"}", t.lastBody);
        Check.eq("removeBouncedContacts removed", Integer.valueOf(2), removed.getInt("removed"));

        // --- batches: a plain object, not a paginated list ---
        t.respond(200, "{\"remaining_count\":300,\"current_batch_id\":null,\"can_send\":true,"
                + "\"history_complete\":true,\"in_progress\":false,\"data\":[{\"id\":\"b_1\","
                + "\"requested_count\":100,\"selected_count\":100,\"created_at\":\"2026-11-20T00:00:00Z\","
                + "\"attempted_count\":100,\"sent_count\":98,\"failed_count\":2}]}");
        SendDartResponse batches = mb.campaigns().batches("cmp_1");
        Check.eq("batches method", "GET", t.lastMethod);
        Check.eq("batches url", "https://api.test/campaigns/cmp_1/batches", t.lastUrl);
        Check.eq("batches remaining_count", Integer.valueOf(300), batches.getInt("remaining_count"));
        Check.isNull("batches current_batch_id null", batches.get("current_batch_id"));
        Check.eq("batches can_send", Boolean.TRUE, batches.getBoolean("can_send"));
        Check.eq("batches row sent_count", Integer.valueOf(98), batches.getInt("data.0.sent_count"));

        // --- managed follow-ups: create / get / update / remove ---
        t.respond(201, "{\"object\":\"campaign_followup\",\"id\":\"fu_1\",\"recipients\":40,\"status\":201}");
        SendDartResponse fu = mb.campaigns().createFollowup("cmp_1", CampaignFollowupRequest.builder()
                .condition(CampaignFollowupRequest.CONDITION_OPENED)
                .delayDays(2).delayHours(6)
                .html("<p>Following up</p>")
                .build());
        Check.eq("createFollowup method", "POST", t.lastMethod);
        Check.eq("createFollowup url", "https://api.test/campaigns/cmp_1/followups", t.lastUrl);
        Check.eq("createFollowup body",
                "{\"condition\":\"opened\",\"delay_days\":2,\"delay_hours\":6,\"html\":\"<p>Following up</p>\"}",
                t.lastBody);
        Check.eq("createFollowup id", "fu_1", fu.getString("id"));
        Check.eq("createFollowup recipients", Integer.valueOf(40), fu.getInt("recipients"));

        t.respond(200, "{\"object\":\"campaign_followup\",\"id\":\"fu_1\",\"condition\":\"opened\","
                + "\"delay\":\"2 days 6 hours\",\"subject\":null,\"html\":\"<p>x</p>\",\"status\":\"scheduled\","
                + "\"run_at\":null,\"sent_count\":0,\"mode\":\"manual\",\"auto_followup\":false,"
                + "\"delay_days\":2,\"delay_hours\":6,\"content_version\":1,\"active\":true,"
                + "\"delivery_counts\":{\"pending\":40,\"sending\":0,\"sent\":0,\"failed\":0,\"canceled\":0}}");
        SendDartResponse got = mb.campaigns().getFollowup("cmp_1", "fu_1");
        Check.eq("getFollowup method", "GET", t.lastMethod);
        Check.eq("getFollowup url", "https://api.test/campaigns/cmp_1/followups/fu_1", t.lastUrl);
        Check.eq("getFollowup mode", "manual", got.getString("mode"));
        Check.eq("getFollowup delay_hours", Integer.valueOf(6), got.getInt("delay_hours"));
        Check.eq("getFollowup delivery_counts.pending", Integer.valueOf(40), got.getInt("delivery_counts.pending"));

        t.respond(200, "{\"object\":\"campaign_followup\",\"id\":\"fu_1\",\"recipients\":12}");
        mb.campaigns().updateFollowup("cmp_1", "fu_1", CampaignFollowupRequest.builder()
                .condition(CampaignFollowupRequest.CONDITION_CLICKED)
                .delayDays(0).delayHours(12)
                .subject("Did you see this?")
                .html("<p>v2</p>")
                .autoFollowup(true)
                .resendPreviouslySent(true)
                .build());
        Check.eq("updateFollowup method", "PATCH", t.lastMethod);
        Check.eq("updateFollowup url", "https://api.test/campaigns/cmp_1/followups/fu_1", t.lastUrl);
        Check.eq("updateFollowup full body",
                "{\"condition\":\"clicked\",\"delay_days\":0,\"delay_hours\":12,\"subject\":\"Did you see this?\","
                        + "\"html\":\"<p>v2</p>\",\"auto_followup\":true,\"resend_previously_sent\":true}",
                t.lastBody);

        t.respond(200, "{\"object\":\"campaign_followup\",\"id\":\"fu_1\",\"canceled\":true}");
        SendDartResponse canceled = mb.campaigns().removeFollowup("cmp_1", "fu_1");
        Check.eq("removeFollowup method", "DELETE", t.lastMethod);
        Check.eq("removeFollowup url", "https://api.test/campaigns/cmp_1/followups/fu_1", t.lastUrl);
        Check.eq("removeFollowup canceled", Boolean.TRUE, canceled.getBoolean("canceled"));

        t.respond(200, "{\"object\":\"campaign_followup\",\"id\":\"fu_1\",\"status\":\"scheduled\"}");
        SendDartResponse retried = mb.campaigns().retryFollowup("cmp_1", "fu/1");
        Check.eq("retryFollowup method", "POST", t.lastMethod);
        Check.eq("retryFollowup url", "https://api.test/campaigns/cmp_1/followups/fu%2F1/retry", t.lastUrl);
        Check.eq("retryFollowup status", "scheduled", retried.getString("status"));

        // --- update: a name-only rename is a plain PATCH { name } ---
        t.respond(200, "{\"object\":\"campaign\",\"id\":\"cmp_1\"}");
        mb.campaigns().update("cmp_1", UpdateCampaignRequest.builder().name("Renamed").build());
        Check.eq("rename body", "{\"name\":\"Renamed\"}", t.lastBody);
    }

    public static void main(String[] args) {
        run();
        Check.finish();
    }
}
