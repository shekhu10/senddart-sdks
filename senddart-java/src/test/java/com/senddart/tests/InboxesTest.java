package com.senddart.tests;

import com.senddart.ListParams;
import com.senddart.SendDart;
import com.senddart.SendDartException;
import com.senddart.SendDartResponse;
import com.senddart.requests.AddInboxThreadLabelsRequest;
import com.senddart.requests.Attachment;
import com.senddart.requests.CreateInboxDraftRequest;
import com.senddart.requests.CreateInboxLabelRequest;
import com.senddart.requests.CreateInboxRequest;
import com.senddart.requests.ForwardInboxThreadEmailRequest;
import com.senddart.requests.InboxAgentTone;
import com.senddart.requests.ListInboxDraftsParams;
import com.senddart.requests.ListInboxThreadsParams;
import com.senddart.requests.ListInboxesParams;
import com.senddart.requests.ReplyInboxThreadEmailRequest;
import com.senddart.requests.SearchInboxThreadsParams;
import com.senddart.requests.SetInboxThreadLabelsRequest;
import com.senddart.requests.UpdateInboxAgentRequest;
import com.senddart.requests.UpdateInboxDraftRequest;
import com.senddart.requests.UpdateInboxLabelRequest;
import com.senddart.requests.UpdateInboxRequest;
import com.senddart.requests.UpdateInboxThreadRequest;

import java.util.Collections;

/** The 29 Inboxes API calls: inboxes, labels, threads, thread emails, drafts and the agent. */
public final class InboxesTest {
    private static final String B = "https://api.test/inboxes";

    public static void run() {
        Check.suite("InboxesTest");
        StubTransport t = new StubTransport();
        SendDart mb = new SendDart("mb_test_key", "https://api.test", t);

        // --- inboxes ---
        String inbox = "{\"object\":\"inbox\",\"id\":\"inb_1\",\"address\":\"support@acme.com\",\"name\":\"Support\","
                + "\"from_name\":null,\"view_mode\":\"list\",\"domain_id\":\"d_1\",\"domain\":\"acme.com\","
                + "\"receiving\":\"ready\",\"forward_address\":null,\"unread\":2,\"drafts\":0,"
                + "\"last_received_at\":null,\"created_at\":\"2026-11-21T00:00:00.000Z\"}";
        t.respond(201, inbox);
        SendDartResponse created = mb.inboxes().create(CreateInboxRequest.builder()
                .emailAddress("support@acme.com").name("Support").receiving(CreateInboxRequest.RECEIVING_DOMAIN).build());
        Check.eq("inbox create method", "POST", t.lastMethod);
        Check.eq("inbox create url", B, t.lastUrl);
        Check.eq("inbox create body",
                "{\"email_address\":\"support@acme.com\",\"name\":\"Support\",\"receiving\":\"domain\"}", t.lastBody);
        Check.eq("inbox receiving", "ready", created.getString("receiving"));
        Check.eq("inbox unread", Integer.valueOf(2), created.getInt("unread"));
        mb.inboxes().create(CreateInboxRequest.builder().local("help").domainId("d_1").fromName("Acme").build());
        Check.eq("inbox create local body",
                "{\"local\":\"help\",\"domain_id\":\"d_1\",\"from_name\":\"Acme\"}", t.lastBody);
        t.respond(200, "{\"object\":\"list\",\"has_more\":false,\"data\":[" + inbox + "]}");
        SendDartResponse list = mb.inboxes().list(ListInboxesParams.builder().limit(10).after("inb_0").build());
        Check.eq("inbox list url", B + "?limit=10&after=inb_0", t.lastUrl);
        Check.eq("inbox list row", "support@acme.com", list.getString("data.0.address"));
        mb.inboxes().list();
        Check.eq("inbox list bare url", B, t.lastUrl);
        t.respond(200, inbox);
        mb.inboxes().get("inb_1");
        Check.eq("inbox get", "GET " + B + "/inb_1", t.lastMethod + " " + t.lastUrl);
        mb.inboxes().update("inb_1", UpdateInboxRequest.builder().name("Help").viewMode("board").build());
        Check.eq("inbox update", "PATCH " + B + "/inb_1", t.lastMethod + " " + t.lastUrl);
        Check.eq("inbox update body", "{\"name\":\"Help\",\"view_mode\":\"board\"}", t.lastBody);
        t.respond(200, "{\"object\":\"inbox\",\"id\":\"inb_1\",\"deleted\":true}");
        SendDartResponse gone = mb.inboxes().remove("inb_1");
        Check.eq("inbox remove", "DELETE " + B + "/inb_1", t.lastMethod + " " + t.lastUrl);
        Check.isNull("inbox remove has no body", t.lastBody);
        Check.eq("inbox remove deleted", Boolean.TRUE, gone.getBoolean("deleted"));

        // --- inbox error carries a machine code ---
        t.respond(422, "{\"statusCode\":422,\"name\":\"validation_error\",\"message\":\"Choose how this inbox should receive.\","
                + "\"code\":\"receiving_choice_required\"}");
        try {
            mb.inboxes().create(CreateInboxRequest.builder().emailAddress("x@acme.com").build());
            Check.isTrue("receiving_choice_required throws", false);
        } catch (SendDartException e) {
            Check.eq("inbox error name", "validation_error", e.getName());
            Check.eq("inbox error code", "receiving_choice_required", e.get("code"));
        }

        // --- labels ---
        t.respond(201, "{\"object\":\"inbox_label\",\"id\":\"lbl_1\",\"inbox_id\":\"inb_1\",\"name\":\"VIP\","
                + "\"color\":\"red\",\"threads\":0}");
        SendDartResponse label = mb.inboxes().labels().create("inb_1",
                CreateInboxLabelRequest.builder().name("VIP").color("red").build());
        Check.eq("label create", "POST " + B + "/inb_1/labels", t.lastMethod + " " + t.lastUrl);
        Check.eq("label create body", "{\"name\":\"VIP\",\"color\":\"red\"}", t.lastBody);
        Check.eq("label object", "inbox_label", label.getString("object"));
        mb.inboxes().labels().list("inb_1");
        Check.eq("label list", "GET " + B + "/inb_1/labels", t.lastMethod + " " + t.lastUrl);
        mb.inboxes().labels().list("inb_1", ListParams.builder().limit(5).build());
        Check.eq("label list paged url", B + "/inb_1/labels?limit=5", t.lastUrl);
        mb.inboxes().labels().update("inb_1", "lbl_1", UpdateInboxLabelRequest.builder().color("blue").build());
        Check.eq("label update", "PATCH " + B + "/inb_1/labels/lbl_1", t.lastMethod + " " + t.lastUrl);
        Check.eq("label update body", "{\"color\":\"blue\"}", t.lastBody);
        mb.inboxes().labels().remove("inb_1", "lbl_1");
        Check.eq("label remove", "DELETE " + B + "/inb_1/labels/lbl_1", t.lastMethod + " " + t.lastUrl);

        // --- threads ---
        String thread = "{\"object\":\"inbox_thread\",\"id\":\"thr_1\",\"inbox_id\":\"inb_1\",\"subject\":\"Hi\","
                + "\"folder\":\"inbox\",\"unread\":true,\"assignee\":null,\"messages\":2,"
                + "\"labels\":[{\"id\":\"lbl_1\",\"name\":\"VIP\",\"color\":\"red\"}]}";
        t.respond(200, "{\"object\":\"list\",\"has_more\":true,\"data\":[" + thread + "]}");
        SendDartResponse threads = mb.inboxes().threads().list("inb_1", ListInboxThreadsParams.builder()
                .folder("archive").label("lbl_1").from("a@b.com", "c@d.com").startDate("2026-11-01")
                .endDate("2026-11-08").unread(true).limit(25).after("thr_0").build());
        Check.eq("thread list url", B + "/inb_1/threads?folder=archive&label=lbl_1&from=a%40b.com%2Cc%40d.com"
                + "&start_date=2026-11-01&end_date=2026-11-08&unread=true&limit=25&after=thr_0", t.lastUrl);
        Check.eq("thread list label", "VIP", threads.getString("data.0.labels.0.name"));
        mb.inboxes().threads().list("inb_1");
        Check.eq("thread list bare url", B + "/inb_1/threads", t.lastUrl);
        mb.inboxes().threads().search("inb_1", SearchInboxThreadsParams.builder()
                .query("invoice is:unread").to("ops@acme.com").build());
        Check.eq("thread search url",
                B + "/inb_1/threads/search?query=invoice%20is%3Aunread&to=ops%40acme.com", t.lastUrl);
        t.respond(200, thread);
        mb.inboxes().threads().get("inb_1", "thr_1");
        Check.eq("thread get", "GET " + B + "/inb_1/threads/thr_1", t.lastMethod + " " + t.lastUrl);
        mb.inboxes().threads().update("inb_1", "thr_1", UpdateInboxThreadRequest.builder()
                .folder("archive").read(true).unassign().build());
        Check.eq("thread update", "PATCH " + B + "/inb_1/threads/thr_1", t.lastMethod + " " + t.lastUrl);
        Check.eq("thread update body", "{\"folder\":\"archive\",\"read\":true,\"assignee\":null}", t.lastBody);
        mb.inboxes().threads().update("inb_1", "thr_1", UpdateInboxThreadRequest.builder().assignee("me@acme.com").build());
        Check.eq("thread assign body", "{\"assignee\":\"me@acme.com\"}", t.lastBody);
        t.respond(200, "{\"object\":\"inbox_thread\",\"id\":\"thr_1\",\"inbox_id\":\"inb_1\",\"deleted\":false,\"folder\":\"trash\"}");
        SendDartResponse trashed = mb.inboxes().threads().remove("inb_1", "thr_1");
        Check.eq("thread remove", "DELETE " + B + "/inb_1/threads/thr_1", t.lastMethod + " " + t.lastUrl);
        Check.eq("thread remove folder", "trash", trashed.getString("folder"));
        t.respond(200, thread);
        mb.inboxes().threads().addLabels("inb_1", "thr_1", AddInboxThreadLabelsRequest.builder().labels("lbl_1", "lbl_2").build());
        Check.eq("thread add labels", "POST " + B + "/inb_1/threads/thr_1/labels", t.lastMethod + " " + t.lastUrl);
        Check.eq("thread add labels body", "{\"labels\":[\"lbl_1\",\"lbl_2\"]}", t.lastBody);
        mb.inboxes().threads().setLabels("inb_1", "thr_1", SetInboxThreadLabelsRequest.builder()
                .labels(Collections.<String>emptyList()).build());
        Check.eq("thread set labels", "PUT " + B + "/inb_1/threads/thr_1/labels", t.lastMethod + " " + t.lastUrl);
        Check.eq("thread set labels clear body", "{\"labels\":[]}", t.lastBody);
        mb.inboxes().threads().removeLabel("inb_1", "thr_1", "lbl_1");
        Check.eq("thread remove label", "DELETE " + B + "/inb_1/threads/thr_1/labels/lbl_1", t.lastMethod + " " + t.lastUrl);

        // --- thread emails, reply, forward ---
        t.respond(200, "{\"object\":\"list\",\"has_more\":false,\"data\":[{\"object\":\"inbox_email\",\"id\":\"msg_1\","
                + "\"inbox_id\":\"inb_1\",\"thread_id\":\"thr_1\",\"direction\":\"in\",\"from\":\"a@b.com\"}]}");
        SendDartResponse emails = mb.inboxes().threads().listEmails("inb_1", "thr_1");
        Check.eq("thread emails", "GET " + B + "/inb_1/threads/thr_1/emails", t.lastMethod + " " + t.lastUrl);
        Check.eq("thread email direction", "in", emails.getString("data.0.direction"));
        t.respond(200, "{\"object\":\"list\",\"has_more\":true,\"data\":[{\"object\":\"inbox_email\",\"id\":\"msg_2\"}]}");
        SendDartResponse page = mb.inboxes().threads().listEmails("inb_1", "thr_1",
                ListParams.builder().limit(1).after("msg_1").build());
        Check.eq("thread emails page url", B + "/inb_1/threads/thr_1/emails?limit=1&after=msg_1", t.lastUrl);
        Check.eq("thread emails has_more", Boolean.TRUE, page.getBoolean("has_more"));
        Check.eq("thread emails page row", "msg_2", page.getString("data.0.id"));
        mb.inboxes().threads().listEmails("inb_1", "thr_1", ListParams.builder().limit(50).build());
        Check.eq("thread emails limit only", B + "/inb_1/threads/thr_1/emails?limit=50", t.lastUrl);
        mb.inboxes().threads().listEmails("inb_1", "thr_1", null);
        Check.eq("thread emails null params", B + "/inb_1/threads/thr_1/emails", t.lastUrl);
        mb.inboxes().threads().getEmail("inb_1", "thr_1", "msg_1");
        Check.eq("thread email get", "GET " + B + "/inb_1/threads/thr_1/emails/msg_1", t.lastMethod + " " + t.lastUrl);
        String sent = "{\"object\":\"email\",\"id\":\"em_9\",\"inbox_id\":\"inb_1\",\"thread_id\":\"thr_1\"}";
        t.respond(200, sent);
        SendDartResponse reply = mb.inboxes().threads().reply("inb_1", "thr_1", "msg_1",
                ReplyInboxThreadEmailRequest.builder().text("Thanks!").replyAll(true).build(), "idem-1");
        Check.eq("reply", "POST " + B + "/inb_1/threads/thr_1/emails/msg_1/reply", t.lastMethod + " " + t.lastUrl);
        Check.eq("reply body", "{\"text\":\"Thanks!\",\"reply_all\":true}", t.lastBody);
        Check.eq("reply idempotency key", "idem-1", t.lastHeaders.get("Idempotency-Key"));
        Check.eq("reply result thread", "thr_1", reply.getString("thread_id"));
        mb.inboxes().threads().reply("inb_1", "thr_1", "msg_1", ReplyInboxThreadEmailRequest.builder().html("<p>x</p>").build());
        Check.isNull("reply without key sends no key", t.lastHeaders.get("Idempotency-Key"));
        mb.inboxes().threads().forward("inb_1", "thr_1", "msg_1", ForwardInboxThreadEmailRequest.builder()
                .to("ops@acme.com").text("FYI")
                .attachments(Collections.singletonList(Attachment.builder().filename("a.txt").content("YQ==").build())).build());
        Check.eq("forward", "POST " + B + "/inb_1/threads/thr_1/emails/msg_1/forward", t.lastMethod + " " + t.lastUrl);
        Check.eq("forward body", "{\"to\":[\"ops@acme.com\"],\"text\":\"FYI\","
                + "\"attachments\":[{\"filename\":\"a.txt\",\"content\":\"YQ==\"}]}", t.lastBody);

        // --- drafts ---
        String draft = "{\"object\":\"inbox_draft\",\"id\":\"drf_1\",\"inbox_id\":\"inb_1\",\"mode\":\"reply\","
                + "\"thread_id\":\"thr_1\",\"to\":[\"a@b.com\"],\"subject\":\"Re: Hi\",\"attachments\":[]}";
        t.respond(201, draft);
        SendDartResponse d = mb.inboxes().drafts().create("inb_1", CreateInboxDraftRequest.builder()
                .mode(CreateInboxDraftRequest.MODE_REPLY).emailId("msg_1").text("Draft").build());
        Check.eq("draft create", "POST " + B + "/inb_1/drafts", t.lastMethod + " " + t.lastUrl);
        Check.eq("draft create body", "{\"mode\":\"reply\",\"email_id\":\"msg_1\",\"text\":\"Draft\"}", t.lastBody);
        Check.eq("draft mode", "reply", d.getString("mode"));
        mb.inboxes().drafts().list("inb_1", ListInboxDraftsParams.builder().limit(5).build());
        Check.eq("draft list url", B + "/inb_1/drafts?limit=5", t.lastUrl);
        mb.inboxes().drafts().list("inb_1");
        Check.eq("draft list bare url", B + "/inb_1/drafts", t.lastUrl);
        mb.inboxes().drafts().get("inb_1", "drf_1");
        Check.eq("draft get", "GET " + B + "/inb_1/drafts/drf_1", t.lastMethod + " " + t.lastUrl);
        mb.inboxes().drafts().update("inb_1", "drf_1", UpdateInboxDraftRequest.builder()
                .to("a@b.com", "c@d.com").subject("Re: Hi").html("<p>x</p>").build());
        Check.eq("draft update", "PATCH " + B + "/inb_1/drafts/drf_1", t.lastMethod + " " + t.lastUrl);
        Check.eq("draft update body",
                "{\"to\":[\"a@b.com\",\"c@d.com\"],\"subject\":\"Re: Hi\",\"html\":\"<p>x</p>\"}", t.lastBody);
        mb.inboxes().drafts().remove("inb_1", "drf_1");
        Check.eq("draft remove", "DELETE " + B + "/inb_1/drafts/drf_1", t.lastMethod + " " + t.lastUrl);
        t.respond(200, sent);
        SendDartResponse ds = mb.inboxes().drafts().send("inb_1", "drf_1", "idem-2");
        Check.eq("draft send", "POST " + B + "/inb_1/drafts/drf_1/send", t.lastMethod + " " + t.lastUrl);
        Check.isNull("draft send has no body", t.lastBody);
        Check.eq("draft send key", "idem-2", t.lastHeaders.get("Idempotency-Key"));
        Check.eq("draft send email id", "em_9", ds.getString("id"));
        mb.inboxes().drafts().send("inb_1", "drf_1");
        Check.isNull("draft send without key", t.lastHeaders.get("Idempotency-Key"));

        // --- agent ---
        String agent = "{\"object\":\"inbox_agent\",\"inbox_id\":\"inb_1\",\"instructions\":\"Be brief.\","
                + "\"actions\":[\"draft_reply\"],\"tone\":{\"length\":20,\"register\":50},"
                + "\"available_actions\":[\"draft_reply\",\"apply_label\"],\"updated_at\":null}";
        t.respond(200, agent);
        SendDartResponse ag = mb.inboxes().agent().get("inb_1");
        Check.eq("agent get", "GET " + B + "/inb_1/agent", t.lastMethod + " " + t.lastUrl);
        Check.eq("agent tone length", Integer.valueOf(20), ag.getInt("tone.length"));
        mb.inboxes().agent().update("inb_1", UpdateInboxAgentRequest.builder().instructions("Be brief.")
                .actions("draft_reply", "archive").tone(InboxAgentTone.builder().length(20).register(80).build()).build());
        Check.eq("agent update", "PATCH " + B + "/inb_1/agent", t.lastMethod + " " + t.lastUrl);
        Check.eq("agent update body", "{\"instructions\":\"Be brief.\",\"actions\":[\"draft_reply\",\"archive\"],"
                + "\"tone\":{\"length\":20,\"register\":80}}", t.lastBody);
    }
}
