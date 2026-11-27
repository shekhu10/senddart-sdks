package com.senddart.tests;

/** Runs every suite in one JVM and exits non-zero if anything failed. */
public final class AllTests {
    public static void main(String[] args) throws Exception {
        EmailsTest.run();
        ContactsTest.run();
        SegmentsCampaignsTest.run();
        DomainsTest.run();
        WebhooksTest.run();
        WebhookKeyConformanceTest.run();
        MiscResourcesTest.run();
        ContractParityTest.run();
        HttpCoreTest.run();
        RecoveryTest.run();
        CampaignOpsTest.run();
        ApiAdditionsTest.run();
        HeadersPaginationTest.run();
        Phase2ApiTest.run();
        InboxesTest.run();
        SdkFixesTest.run();
        Check.finish();
    }
}
