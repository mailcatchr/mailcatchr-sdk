# frozen_string_literal: true

require "json"
require "net/http"
require "uri"

# Hand-written client over the mailcatchr v1 public API, mirroring the
# TypeScript SDK: mailboxes (list, create), messages (list, get, wait_for),
# send, and TOTP codes. Standard library only.
module Mailcatchr
  DEFAULT_BASE_URL = "https://api.mailcatchr.com"
  USER_AGENT = "mailcatchr-sdk-ruby/#{VERSION}"

  # A non-2xx answer from the API. +body+ is the parsed JSON, the raw text, or nil.
  class ApiError < StandardError
    attr_reader :status, :body

    def initialize(status, body)
      super("mailcatchr API #{status}")
      @status = status
      @body = body
    end
  end

  Mailbox = Struct.new(:id, :workspace_id, :group_id, :name, :subdomain, :retention_days, :outbound_enabled,
                       :daily_inbound_used, :created_at, keyword_init: true) do
    def self.from_h(h)
      new(id: h["id"], workspace_id: h["workspaceId"], group_id: h["groupId"], name: h["name"], subdomain: h["subdomain"],
          retention_days: h["retentionDays"], outbound_enabled: h["outboundEnabled"], daily_inbound_used: h["dailyInboundUsed"],
          created_at: h["createdAt"])
    end
  end

  MessageSummary = Struct.new(:id, :from, :to, :subject, :received_at, :size_bytes, :attachment_count, keyword_init: true) do
    def self.from_h(h)
      new(id: h["id"], from: h["from"], to: h["to"], subject: h["subject"], received_at: h["receivedAt"],
          size_bytes: h["sizeBytes"], attachment_count: h["attachmentCount"])
    end
  end

  MessageAttachment = Struct.new(:id, :filename, :content_type, :content_id, :inline, :size_bytes, :virus_scan_status,
                                 keyword_init: true) do
    def self.from_h(h)
      new(id: h["id"], filename: h["filename"], content_type: h["contentType"], content_id: h["contentId"],
          inline: h["isInline"], size_bytes: h["sizeBytes"], virus_scan_status: h["virusScanStatus"].to_s)
    end
  end

  MessageDetail = Struct.new(:id, :from, :to, :cc, :bcc, :reply_to, :subject, :text_body, :html_body, :headers_json,
                             :spf_result, :envelope_from, :remote_ip, :received_at, :size_bytes, :attachments,
                             keyword_init: true) do
    def self.from_h(h)
      new(id: h["id"], from: h["from"], to: h["to"], cc: h["cc"], bcc: h["bcc"], reply_to: h["replyTo"], subject: h["subject"],
          text_body: h["textBody"], html_body: h["htmlBody"], headers_json: h["headersJson"], spf_result: h["spfResult"],
          envelope_from: h["envelopeFrom"], remote_ip: h["remoteIp"], received_at: h["receivedAt"], size_bytes: h["sizeBytes"],
          attachments: (h["attachments"] || []).map { |a| MessageAttachment.from_h(a) })
    end
  end

  SendResult = Struct.new(:outbound_send_id, :message_id, :status, keyword_init: true) do
    def self.from_h(h)
      new(outbound_send_id: h["outboundSendId"], message_id: h["messageId"], status: h["status"])
    end
  end

  TotpCode = Struct.new(:code, :expires_at, :expires_in_seconds, keyword_init: true) do
    def self.from_h(h)
      new(code: h["code"], expires_at: h["expiresAt"], expires_in_seconds: h["expiresInSeconds"])
    end
  end

  # Query string for the params, dropping nil and empty values; "" when nothing remains.
  def self.build_query(params)
    kept = params.reject { |_, v| v.nil? || v.to_s.empty? }
    kept.empty? ? "" : "?#{URI.encode_www_form(kept)}"
  end

  # JSON when it parses, the text otherwise, nil when empty.
  def self.parse_error_body(raw)
    return nil if raw.nil? || raw.empty?

    JSON.parse(raw)
  rescue JSON::ParserError
    raw
  end

  # @api private
  class Transport
    def initialize(api_key:, base_url:, timeout:)
      @api_key = api_key
      @base_url = base_url.sub(%r{/+\z}, "")
      @timeout = timeout
    end

    def request(method, path, body: nil, timeout: nil)
      res = perform(method, path, body: body, timeout: timeout, accept: "application/json")
      return nil if res.code.to_i == 204
      return nil if res.body.nil? || res.body.empty?

      JSON.parse(res.body)
    end

    # The response body as it was sent, for a file.
    def download(path)
      perform(:get, path, body: nil, timeout: nil, accept: "*/*").body.to_s.b
    end

    private

    def perform(method, path, body:, timeout:, accept:)
      uri = URI.parse("#{@base_url}#{path}")
      req = build(method, uri)
      req["Authorization"] = "Bearer #{@api_key}"
      req["Accept"] = accept
      req["Content-Type"] = "application/json"
      req["User-Agent"] = USER_AGENT
      req.body = JSON.generate(body) unless body.nil?

      http = Net::HTTP.new(uri.host, uri.port)
      http.use_ssl = uri.scheme == "https"
      http.open_timeout = 10
      http.read_timeout = timeout || @timeout
      res = http.request(req)

      status = res.code.to_i
      raise ApiError.new(status, Mailcatchr.parse_error_body(res.body)) unless (200..299).cover?(status)

      res
    end

    def build(method, uri)
      case method
      when :get then Net::HTTP::Get.new(uri)
      when :post then Net::HTTP::Post.new(uri)
      else raise ArgumentError, "unsupported method #{method}"
      end
    end
  end

  class Mailboxes
    def initialize(transport)
      @t = transport
    end

    # Every mailbox the key can read.
    def list
      @t.request(:get, "/v1/mailboxes").map { |m| Mailbox.from_h(m) }
    end

    def create(workspace_id, name:, retention_days: nil, group_id: nil)
      body = { "name" => name, "retentionDays" => retention_days, "groupId" => group_id }
      Mailbox.from_h(@t.request(:post, "/v1/workspaces/#{workspace_id}/mailboxes/", body: body))
    end
  end

  class Messages
    def initialize(transport)
      @t = transport
    end

    def list(mailbox_id, limit: nil, before: nil)
      qs = Mailcatchr.build_query("limit" => limit, "before" => before)
      @t.request(:get, "/v1/mailboxes/#{mailbox_id}/messages#{qs}").map { |m| MessageSummary.from_h(m) }
    end

    def get(mailbox_id, message_id)
      MessageDetail.from_h(@t.request(:get, "/v1/mailboxes/#{mailbox_id}/messages/#{message_id}"))
    end

    # One attachment's bytes, as a binary string. The id comes from the message's attachments. An attachment the
    # virus scan flagged is refused with a 403.
    def download_attachment(mailbox_id, message_id, attachment_id)
      @t.download("/v1/mailboxes/#{mailbox_id}/messages/#{message_id}/attachments/#{attachment_id}")
    end

    # Long-polls until a message matching every filter arrives. Returns nil when the server's timeout fires first.
    def wait_for(mailbox_id, to: nil, subject: nil, from: nil, since: nil, timeout_seconds: 30)
      qs = Mailcatchr.build_query("subject" => subject, "from" => from, "to" => to, "since" => since,
                                  "timeout" => timeout_seconds)
      # The server holds the connection for up to timeout_seconds; leave headroom for the round trip.
      body = @t.request(:get, "/v1/mailboxes/#{mailbox_id}/messages/await#{qs}", timeout: timeout_seconds + 15)
      body.nil? ? nil : MessageSummary.from_h(body)
    end
  end

  class Totps
    def initialize(transport)
      @t = transport
    end

    # The current code for a stored authenticator.
    def code(totp_id)
      TotpCode.from_h(@t.request(:get, "/v1/totp/#{totp_id}/code"))
    end
  end

  class Client
    attr_reader :mailboxes, :messages, :totps

    def initialize(api_key:, base_url: DEFAULT_BASE_URL, timeout: 30)
      raise ArgumentError, "api_key is required" if api_key.nil? || api_key.strip.empty?

      @t = Transport.new(api_key: api_key, base_url: base_url, timeout: timeout)
      @mailboxes = Mailboxes.new(@t)
      @messages = Messages.new(@t)
      @totps = Totps.new(@t)
    end

    # Queues an outbound email from the mailbox.
    def send_message(mailbox_id, from:, to:, subject:, text_body: nil, html_body: nil, cc: nil, bcc: nil, reply_to: nil)
      body = { "from" => from, "to" => to, "cc" => cc, "bcc" => bcc, "replyTo" => reply_to, "subject" => subject,
               "textBody" => text_body, "htmlBody" => html_body }
      SendResult.from_h(@t.request(:post, "/v1/mailboxes/#{mailbox_id}/send", body: body))
    end
  end
end
