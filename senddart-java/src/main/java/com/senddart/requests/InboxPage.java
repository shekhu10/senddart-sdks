package com.senddart.requests;

import com.senddart.ListParams;
import com.senddart.http.Query;

abstract class InboxPage {
    private final ListParams page;

    InboxPage(ListParams.Builder builder) { page = builder.build(); }

    public void applyTo(Query query) { page.applyTo(query); }
}
