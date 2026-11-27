# frozen_string_literal: true

module SendDart
  module Domains
    # The deprecation message every retired DNS auto-setup method prints.
    DNS_SETUP_DEPRECATION = "Automatic DNS setup was retired on 2026-10-15; the API now answers 410 " \
                            "dns_setup_disabled. Add the records from Domains.get / Domains.records_csv at your " \
                            "DNS provider. This method will be removed in 2.0."

    class << self
      # HTTPS readiness; an unavailable host schedules server-side repair.
      # { "custom_host", "status", "checked_at" }; "status" is a plain String:
      # "ready", "unavailable", or "none" — no tracking subdomain; mail is
      # sent untracked (older servers answered "shared" instead).
      def tracking_health(domain_id)
        Client.request(:get, "/domains/#{Client.path_escape(domain_id)}/tracking-health")
      end

      # Register a sending domain. POST /domains
      def create(params)
        Client.request(:post, "/domains", body: params)
      end

      # GET /domains/:id. A domain carries read-only "tracking_active" (true /
      # false; nil or absent on older servers): true only when open/click
      # tracking is on AND the domain's tracking subdomain is verified —
      # tracking runs only through a verified tracking subdomain.
      def get(domain_id)
        Client.request(:get, "/domains/#{Client.path_escape(domain_id)}")
      end

      # GET /domains — with no pagination params one page carries up to 1,000
      # domains and `has_more` reports any truncation; pass `limit` and walk
      # `after` to read past that. Rows still pending a DNS-TXT ownership claim
      # are excluded; read those through get_claim instead.
      def list(params = {})
        Client.request(:get, "/domains", query: Client.pagination(params))
      end

      # Check a domain's live MX records before adding receiving.
      # `ours` is true only when every MX host is SendDart's. A DNS failure
      # answers { has_mx: false, ours: false, records: [] }, not an error.
      # GET /domains/mx-check?name=
      def mx_check(name)
        Client.request(:get, "/domains/mx-check", query: { name: name })
      end

      # Download the domain's DNS records as CSV text (a String, not JSON).
      # GET /domains/:id/records.csv
      def records_csv(domain_id)
        Client.request(:get, "/domains/#{Client.path_escape(domain_id)}/records.csv", raw: true)
      end

      # PATCH /domains/:id (returns the slim ack { object: "domain", id }).
      def update(domain_id, params)
        Client.request(:patch, "/domains/#{Client.path_escape(domain_id)}", body: params)
      end

      # Trigger DNS verification. POST /domains/:id/verify
      def verify(domain_id)
        Client.request(:post, "/domains/#{Client.path_escape(domain_id)}/verify")
      end

      # Claim a domain already verified in another account. POST /domains/claim
      def claim(params)
        Client.request(:post, "/domains/claim", body: params)
      end

      # Retrieve a domain's claim record. GET /domains/:id/claim
      def get_claim(domain_id)
        Client.request(:get, "/domains/#{Client.path_escape(domain_id)}/claim")
      end

      # Verify a domain claim's TXT record. POST /domains/:id/claim/verify
      def verify_claim(domain_id)
        Client.request(:post, "/domains/#{Client.path_escape(domain_id)}/claim/verify")
      end

      # Detect the DNS provider and available one-click apply methods.
      # GET /domains/:id/dns/detect
      #
      # @deprecated Automatic DNS setup was retired on 2026-10-15; the API now
      #   answers 410 dns_setup_disabled. Add the records from Domains.get /
      #   Domains.records_csv at your DNS provider. Removed in 2.0.
      def detect_dns(domain_id)
        warn_dns_deprecated(:detect_dns)
        Client.request(:get, "/domains/#{Client.path_escape(domain_id)}/dns/detect")
      end

      # Apply DNS records via the Cloudflare API, then auto-verify.
      # POST /domains/:id/dns/cloudflare — params: { token: "..." }
      #
      # @deprecated Automatic DNS setup was retired on 2026-10-15; the API now
      #   answers 410 dns_setup_disabled. Add the records from Domains.get /
      #   Domains.records_csv at your DNS provider. Removed in 2.0.
      def apply_cloudflare_dns(domain_id, params)
        warn_dns_deprecated(:apply_cloudflare_dns)
        Client.request(:post, "/domains/#{Client.path_escape(domain_id)}/dns/cloudflare", body: params)
      end

      # Apply DNS records via the GoDaddy API, then auto-verify.
      # POST /domains/:id/dns/godaddy — params: { key: "...", secret: "..." }
      #
      # @deprecated Automatic DNS setup was retired on 2026-10-15; the API now
      #   answers 410 dns_setup_disabled. Add the records from Domains.get /
      #   Domains.records_csv at your DNS provider. Removed in 2.0.
      def apply_godaddy_dns(domain_id, params)
        warn_dns_deprecated(:apply_godaddy_dns)
        Client.request(:post, "/domains/#{Client.path_escape(domain_id)}/dns/godaddy", body: params)
      end

      # Apply DNS records via the Namecheap API (existing records preserved),
      # then auto-verify. POST /domains/:id/dns/namecheap
      # params: { apiUser: "...", apiKey: "...", userName: "..." } — camelCase,
      # the same spelling every SendDart SDK uses. `api_user` and `api_key`
      # are accepted aliases, and the optional username may also be spelled
      # `username`, but there is NO `user_name` alias: the API ignores that key,
      # so a username sent under it is silently dropped.
      #
      # @deprecated Automatic DNS setup was retired on 2026-10-15; the API now
      #   answers 410 dns_setup_disabled. Add the records from Domains.get /
      #   Domains.records_csv at your DNS provider. Removed in 2.0.
      def apply_namecheap_dns(domain_id, params)
        warn_dns_deprecated(:apply_namecheap_dns)
        Client.request(:post, "/domains/#{Client.path_escape(domain_id)}/dns/namecheap", body: params)
      end

      # DELETE /domains/:id
      def delete(domain_id)
        Client.request(:delete, "/domains/#{Client.path_escape(domain_id)}")
      end

      private

      # Kernel#warn goes to $stderr and is silenced by `ruby -W0` ($VERBOSE nil).
      # The request still goes out, so existing callers keep working until 2.0.
      def warn_dns_deprecated(method_name)
        warn "[DEPRECATION] SendDart::Domains.#{method_name} is deprecated. #{DNS_SETUP_DEPRECATION}"
      end
    end
  end
end
