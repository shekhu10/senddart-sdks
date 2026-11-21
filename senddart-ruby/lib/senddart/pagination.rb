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
    def paginate(fetch = nil, params = {}, &block)
      if block
        raise ArgumentError, "SendDart.paginate takes a list method or a block, not both" if fetch.respond_to?(:call)

        params = fetch unless fetch.nil?
        fetch = block
      end
      raise ArgumentError, "SendDart.paginate needs a list method or a block" unless fetch.respond_to?(:call)
      raise ArgumentError, "SendDart.paginate params must be a Hash" unless params.is_a?(Hash)
      unless Client.opt(params, :before).nil?
        raise ArgumentError, "SendDart.paginate walks forward with `after`; drop `before`"
      end

      Enumerator.new do |yielder|
        page_params = params
        loop do
          page = fetch.call(page_params)
          data = page.is_a?(Hash) ? Array(page["data"]) : []
          data.each { |item| yielder << item }

          last_id = data.last.is_a?(Hash) ? data.last["id"] : nil
          break unless last_id && page["has_more"] == true

          page_params = Client.without(params, :after).merge(after: last_id)
        end
      end
    end
  end
end
