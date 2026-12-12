# frozen_string_literal: true

module SendDart
  class << self
    # Walk every page of a cursor-paginated list and yield each item, lazily:
    # the next page is requested only when the enumerator gets there. Returns
    # an Enumerator, so `.first(250)`, `.each_slice`, `.lazy.select` all work.
    #
    # Pass a list method (anything responding to #call(params)) and its params:
    #
    #   SendDart.paginate(SendDart::Campaigns.method(:list), { limit: 100 }).each do |campaign|
    #     puts campaign["id"]
    #   end
    #
    # or a block, for lists that take an id first:
    #
    #   SendDart.paginate({ limit: 100 }) { |page| SendDart::Segments.contacts(seg_id, page) }.to_a
    #
    # Pages forward with `after` = the last item's id until `has_more` is
    # false (an `after` in params is the starting cursor). `before` is not
    # supported here — it pages backwards and cannot be combined with `after`.
    #
    # The cursor is the last row's "id", or its "email_id" for rows that have
    # no id of their own (SendDart::Polls.list). A page that says `has_more`
    # but offers no cursor to continue from (no rows, or a last row with
    # neither key) raises SendDart::Error `pagination_error` rather than
    # ending early and passing a partial list off as the whole one. A cursor
    # that repeats ends the walk, so a server that ignores `after` cannot
    # loop forever.
    def paginate(fetch = nil, params = {}, &block)
      if block
        raise ArgumentError, "SendDart.paginate takes a list method or a block, not both" if fetch.respond_to?(:call)

        params = fetch unless fetch.nil?
        fetch = block
      end
      raise ArgumentError, "SendDart.paginate needs a list method or a block" unless fetch.respond_to?(:call)
      raise ArgumentError, "SendDart.paginate params must be a Hash" unless params.is_a?(Hash)
      unless Client.opt(params, :before).nil?
        raise ArgumentError, Locales.message(locale, "pagination.forward", "SendDart.paginate walks forward with `after`; drop `before`")
      end

      Enumerator.new do |yielder|
        page_params = params
        loop do
          page = fetch.call(page_params)
          data = page.is_a?(Hash) ? Array(page["data"]) : []
          data.each { |item| yielder << item }

          break unless page.is_a?(Hash) && page["has_more"] == true

          cursor = page_cursor(data.last)
          if cursor.nil?
            raise SendDart::Error.new(
              Locales.message(locale, "pagination.cursor",
                             "SendDart.paginate: the page reports has_more but its last row has no `id` or `email_id` " \
              "to continue from — stopping here would silently drop the remaining rows."),
              status_code: 0,
              error_name: "pagination_error"
            )
          end
          break if cursor == Client.opt(page_params, :after).to_s

          page_params = Client.without(params, :after).merge(after: cursor)
        end
      end
    end

    private

    # The `after` cursor a row offers: its "id", else its "email_id".
    def page_cursor(row)
      return nil unless row.is_a?(Hash)

      cursor = [row["id"], row["email_id"]].find { |v| (v.is_a?(String) && !v.empty?) || v.is_a?(Integer) }
      cursor.nil? ? nil : cursor.to_s
    end
  end
end
