# frozen_string_literal: true

module SendDart
  # Shared team inboxes: the inbox, its labels, conversations (threads) and
  # their emails, drafts, and the AI agent settings. Path ids come first, in
  # path order, then one params hash.
  #
  # Lists answer { "object" => "list", "has_more", "data" }. A refusal from the
  # inbox rules is a 422 `validation_error` (404 `not_found`) whose body also
  # carries a machine "code" (e.g. "receiving_choice_required") — read it from
  # `SendDart::Error#body["code"]`.
  module Inboxes
    # Thread list / search filters, in the order they are sent.
    THREAD_QUERY = %i[folder label query from to start_date end_date unread limit after].freeze

    class << self
      # Create an inbox. POST /inboxes — params: { email_address: } or
      # { local:, domain_id: }, plus name:, from_name:, receiving: ("domain" |
      # "forward", asked only when the domain cannot receive yet). Returns the
      # "inbox": "id", "address", "name", "from_name", "view_mode",
      # "domain_id", "domain", "domain_status" (the domain's verification
      # status, or nil), "receiving" ("forward" | "ready" | "pending" | "off"),
      # "forward_address", "unread", "drafts", "last_received_at",
      # "created_at".
      def create(params)
        Client.request(:post, "/inboxes", body: params)
      end

      # List the workspace's inboxes (limit / after / before). GET /inboxes
      def list(params = {})
        Client.request(:get, "/inboxes", query: Client.pagination(params))
      end

      # GET /inboxes/:id
      def get(inbox_id)
        Client.request(:get, "/inboxes/#{Client.path_escape(inbox_id)}")
      end

      # PATCH /inboxes/:id — params: { name:, from_name:, view_mode: ("list" | "board") }
      def update(inbox_id, params)
        Client.request(:patch, "/inboxes/#{Client.path_escape(inbox_id)}", body: params)
      end

      # Delete an inbox with its threads, labels and drafts (the messages stay
      # under Emails). Returns { "object" => "inbox", "id", "deleted" => true }.
      # DELETE /inboxes/:id
      def delete(inbox_id)
        Client.request(:delete, "/inboxes/#{Client.path_escape(inbox_id)}")
      end

      # File mail sent to the inbox's address that is not in it yet (mail from
      # before the inbox existed, anything the live filing missed) into its
      # conversations. Each call files what fits in a few seconds and returns
      # { "object" => "inbox_import", "inbox_id", "imported", "more" }; call
      # again while "more" is true. Safe to repeat: mail already in the inbox
      # is skipped. Needs a full-access key. POST /inboxes/:id/import
      #
      #   loop { break unless SendDart::Inboxes.import(inbox_id)["more"] }
      def import(inbox_id)
        Client.request(:post, "/inboxes/#{Client.path_escape(inbox_id)}/import")
      end

      # @api private — "/inboxes/:id" + the (already escaped) segments that follow it.
      def path(inbox_id, *segments)
        (["/inboxes", Client.path_escape(inbox_id)] + segments.map { |s| s.is_a?(Symbol) ? s.to_s : s }).join("/")
      end
    end

    # SendDart::Inboxes::Labels — an inbox's labels.
    module Labels
      class << self
        # POST /inboxes/:id/labels — params: { name:, color: } (gray, red,
        # orange, amber, green, teal, blue, violet, pink). Returns { "object" =>
        # "inbox_label", "id", "inbox_id", "name", "color", "threads" }.
        def create(inbox_id, params)
          Client.request(:post, Inboxes.path(inbox_id, :labels), body: params)
        end

        # Every label with how many threads carry it. GET /inboxes/:id/labels
        def list(inbox_id, params = {})
          Client.request(:get, Inboxes.path(inbox_id, :labels), query: Client.pagination(params))
        end

        # PATCH /inboxes/:id/labels/:label_id — params: { name:, color: }
        def update(inbox_id, label_id, params)
          Client.request(:patch, Inboxes.path(inbox_id, :labels, Client.path_escape(label_id)), body: params)
        end

        # The label comes off every thread; the threads stay.
        # DELETE /inboxes/:id/labels/:label_id
        def delete(inbox_id, label_id)
          Client.request(:delete, Inboxes.path(inbox_id, :labels, Client.path_escape(label_id)))
        end
      end
    end

    # SendDart::Inboxes::Threads — conversations and their emails.
    module Threads
      class << self
        # One page of conversations, most recently active first. Filters:
        # folder: ("inbox" default, "sent", "archive", "spam", "trash"),
        # label: (label id), query: (dashboard search syntax), from: / to:
        # (String or Array), start_date: / end_date: (YYYY-MM-DD, end
        # exclusive), unread: (true/false); paging limit: / after: (`before`
        # is a 422). GET /inboxes/:id/threads
        def list(inbox_id, params = {})
          Client.request(:get, Inboxes.path(inbox_id, :threads), query: Client.list_filters(params, *THREAD_QUERY))
        end

        # Search conversations — same filters and answer as `list`; looks
        # across Inbox, Sent and Archive unless `folder` is spam or trash.
        # GET /inboxes/:id/threads/search
        def search(inbox_id, params)
          Client.request(:get, Inboxes.path(inbox_id, :threads, :search),
                         query: Client.list_filters(params, *THREAD_QUERY))
        end

        # GET /inboxes/:id/threads/:thread_id
        def get(inbox_id, thread_id)
          Client.request(:get, thread_path(inbox_id, thread_id))
        end

        # Move, mark read or assign. PATCH /inboxes/:id/threads/:thread_id —
        # params: { folder:, read: (or unread:), assignee: (address or nil) }
        def update(inbox_id, thread_id, params)
          Client.request(:patch, thread_path(inbox_id, thread_id), body: params)
        end

        # Moves the conversation to Trash; one already in Trash is removed for
        # good. Returns { "object" => "inbox_thread", "id", "inbox_id",
        # "deleted", "folder" => "trash" }. DELETE /inboxes/:id/threads/:thread_id
        def delete(inbox_id, thread_id)
          Client.request(:delete, thread_path(inbox_id, thread_id))
        end

        # Add labels; returns the thread. POST …/threads/:thread_id/labels —
        # params: { labels: [label ids] }
        def add_labels(inbox_id, thread_id, params)
          Client.request(:post, "#{thread_path(inbox_id, thread_id)}/labels", body: params)
        end

        # Make these the thread's only labels ([] clears); returns the thread.
        # PUT …/threads/:thread_id/labels
        def set_labels(inbox_id, thread_id, params)
          Client.request(:put, "#{thread_path(inbox_id, thread_id)}/labels", body: params)
        end

        # Take one label off; returns the thread.
        # DELETE …/threads/:thread_id/labels/:label_id
        def remove_label(inbox_id, thread_id, label_id)
          Client.request(:delete, "#{thread_path(inbox_id, thread_id)}/labels/#{Client.path_escape(label_id)}")
        end

        # The conversation's messages, oldest first, as { "object" => "list",
        # "has_more", "data" }. params: { limit: (1-100, default 100), after:
        # (the last email "id" of the previous page) }; call again while
        # "has_more" is true. GET …/threads/:thread_id/emails
        def list_emails(inbox_id, thread_id, params = {})
          Client.request(:get, "#{thread_path(inbox_id, thread_id)}/emails",
                         query: Client.filters(params, :limit, :after))
        end

        # One message ("inbox_email"). GET …/threads/:thread_id/emails/:email_id
        def get_email(inbox_id, thread_id, email_id)
          Client.request(:get, email_path(inbox_id, thread_id, email_id))
        end

        # Reply from the inbox address — to the sender, everyone with
        # `reply_all: true`, or `to:`. params: { html: | text:, to:, cc:, bcc:,
        # subject:, reply_all:, attachments: }. Needs a full-access key;
        # `idempotency_key` is honoured. Returns { "object" => "email", "id",
        # "inbox_id", "thread_id", "suppressed" } — "suppressed" lists the
        # recipients left out because they are on the suppression list (always
        # present, usually empty). POST …/emails/:email_id/reply
        def reply(inbox_id, thread_id, email_id, params, options = {})
          Client.request(:post, "#{email_path(inbox_id, thread_id, email_id)}/reply", body: params, options: options)
        end

        # Forward (`to:` required); the original is quoted and its files
        # attached. Same answer and idempotency as `reply`, plus
        # "skipped_attachments" (the original files that could not be
        # attached, by name) when there were any.
        # POST …/emails/:email_id/forward
        def forward(inbox_id, thread_id, email_id, params, options = {})
          Client.request(:post, "#{email_path(inbox_id, thread_id, email_id)}/forward", body: params, options: options)
        end

        private

        def thread_path(inbox_id, thread_id)
          Inboxes.path(inbox_id, :threads, Client.path_escape(thread_id))
        end

        def email_path(inbox_id, thread_id, email_id)
          "#{thread_path(inbox_id, thread_id)}/emails/#{Client.path_escape(email_id)}"
        end
      end
    end

    # SendDart::Inboxes::Drafts — unsent messages.
    module Drafts
      class << self
        # Open a draft. POST /inboxes/:id/drafts — params: { mode: ("compose"
        # default, "reply", "reply_all", "forward"), email_id: (every mode but
        # compose), to:, cc:, bcc:, subject:, html:, text:, attachments:
        # [{ filename:, content: (base64), content_type: }] }. A message has at
        # most one open answer: asking again returns it.
        def create(inbox_id, params = {})
          Client.request(:post, Inboxes.path(inbox_id, :drafts), body: params)
        end

        # Most recently edited first. GET /inboxes/:id/drafts
        def list(inbox_id, params = {})
          Client.request(:get, Inboxes.path(inbox_id, :drafts), query: Client.pagination(params))
        end

        # GET /inboxes/:id/drafts/:draft_id
        def get(inbox_id, draft_id)
          Client.request(:get, Inboxes.path(inbox_id, :drafts, Client.path_escape(draft_id)))
        end

        # PATCH /inboxes/:id/drafts/:draft_id — params: { to:, cc:, bcc:, subject:, html:, text: }
        def update(inbox_id, draft_id, params)
          Client.request(:patch, Inboxes.path(inbox_id, :drafts, Client.path_escape(draft_id)), body: params)
        end

        # Discard a draft. DELETE /inboxes/:id/drafts/:draft_id
        def delete(inbox_id, draft_id)
          Client.request(:delete, Inboxes.path(inbox_id, :drafts, Client.path_escape(draft_id)))
        end

        # Send the draft from the inbox address and file it in its
        # conversation. Needs a full-access key; `idempotency_key` is honoured.
        # Returns { "object" => "email", "id", "inbox_id", "thread_id",
        # "suppressed" } (and "skipped_attachments" when some files could not
        # be attached) — see Threads.reply.
        # POST /inboxes/:id/drafts/:draft_id/send
        def send(inbox_id, draft_id, options = {})
          Client.request(:post, "#{Inboxes.path(inbox_id, :drafts, Client.path_escape(draft_id))}/send", options: options)
        end
      end
    end

    # SendDart::Inboxes::Agent — the inbox's AI agent settings.
    module Agent
      class << self
        # { "object" => "inbox_agent", "inbox_id", "instructions", "actions",
        # "tone" => { "length", "register" }, "available_actions",
        # "updated_at" }. GET /inboxes/:id/agent
        def get(inbox_id)
          Client.request(:get, Inboxes.path(inbox_id, :agent))
        end

        # PATCH /inboxes/:id/agent — params: { instructions:, actions: [...],
        # tone: { length: 0-100, register: 0-100 } }
        def update(inbox_id, params)
          Client.request(:patch, Inboxes.path(inbox_id, :agent), body: params)
        end
      end
    end
  end
end
