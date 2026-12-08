# frozen_string_literal: true

require "minitest/autorun"
require "socket"
require "json"
require "mailcatchr"

# A tiny HTTP/1.1 server on a TCPServer: enough to record requests and answer canned responses.
class FakeApi
  attr_reader :seen, :port

  def initialize
    @routes = {}
    @seen = []
    @server = TCPServer.new("127.0.0.1", 0)
    @port = @server.addr[1]
    @thread = Thread.new { loop { handle(@server.accept) } }
  end

  def route(method, path, status, payload = nil)
    @routes["#{method} #{path}"] = [status, payload.nil? ? "" : JSON.generate(payload)]
  end

  def route_raw(method, path, status, bytes)
    @routes["#{method} #{path}"] = [status, bytes]
  end

  def stop
    @thread.kill
    @server.close
  end

  private

  def handle(sock)
    request_line = sock.gets
    method, target, = request_line.split(" ")
    headers = {}
    while (line = sock.gets) && line != "\r\n"
      k, v = line.split(": ", 2)
      headers[k.downcase] = v.strip
    end
    body = headers["content-length"] ? sock.read(headers["content-length"].to_i) : ""
    @seen << { method: method, path: target, headers: headers, body: body }
    status, payload = @routes.fetch("#{method} #{target.split('?').first}", [404, ""])
    sock.write("HTTP/1.1 #{status} X\r\nContent-Type: application/json\r\nContent-Length: #{payload.bytesize}\r\nConnection: close\r\n\r\n#{payload}")
  rescue StandardError
    nil
  ensure
    sock.close
  end
end

class ClientTest < Minitest::Test
  def setup
    @api = FakeApi.new
    @mc = Mailcatchr::Client.new(api_key: "mc_live_test", base_url: "http://127.0.0.1:#{@api.port}/")
  end

  def teardown
    @api.stop
  end

  def last
    @api.seen.last
  end

  def test_requires_an_api_key
    assert_raises(ArgumentError) { Mailcatchr::Client.new(api_key: " ") }
  end

  def test_lists_mailboxes_with_bearer_and_user_agent
    @api.route("GET", "/v1/mailboxes", 200, [{ "id" => "m1", "workspaceId" => "w1", "groupId" => nil, "name" => "ci",
                                               "subdomain" => "k7m2x9qd", "retentionDays" => 3, "outboundEnabled" => false,
                                               "dailyInboundUsed" => 2, "createdAt" => "t" }])
    boxes = @mc.mailboxes.list
    assert_equal ["k7m2x9qd"], boxes.map(&:subdomain)
    assert_equal "Bearer mc_live_test", last[:headers]["authorization"]
    assert last[:headers]["user-agent"].start_with?("mailcatchr-sdk-ruby/")
  end

  def test_creates_a_mailbox_with_camel_case_body
    @api.route("POST", "/v1/workspaces/w1/mailboxes/", 201, { "id" => "m2", "workspaceId" => "w1", "name" => "pr",
                                                            "subdomain" => "pr", "retentionDays" => 7, "outboundEnabled" => false,
                                                            "dailyInboundUsed" => 0, "createdAt" => "t" })
    box = @mc.mailboxes.create("w1", name: "pr", retention_days: 7)
    assert_equal "m2", box.id
    assert_equal({ "name" => "pr", "retentionDays" => 7, "groupId" => nil }, JSON.parse(last[:body]))
  end

  def test_wait_for_returns_summary_and_sends_filters
    @api.route("GET", "/v1/mailboxes/m1/messages/await", 200, { "id" => "x1", "from" => "noreply@acme.dev",
                                                              "to" => "alice@k7m2x9qd.mailcatchr.com", "subject" => "Reset your password",
                                                              "receivedAt" => "t", "sizeBytes" => 812, "attachmentCount" => 0 })
    summary = @mc.messages.wait_for("m1", to: "alice@k7m2x9qd.mailcatchr.com", subject: "Reset", timeout_seconds: 5)
    assert_equal "Reset your password", summary.subject
    path = last[:path]
    assert path.start_with?("/v1/mailboxes/m1/messages/await?")
    assert_includes path, "to=alice%40k7m2x9qd.mailcatchr.com"
    assert_includes path, "subject=Reset"
    assert_includes path, "timeout=5"
    refute_includes path, "from="
  end

  def test_wait_for_returns_nil_on_204
    @api.route("GET", "/v1/mailboxes/m1/messages/await", 204)
    assert_nil @mc.messages.wait_for("m1", to: "nobody@k7m2x9qd.mailcatchr.com", timeout_seconds: 1)
  end

  def test_get_message_maps_detail_and_attachments
    @api.route("GET", "/v1/mailboxes/m1/messages/x1", 200, { "id" => "x1", "from" => "a", "to" => "b", "subject" => "s",
                                                           "textBody" => "hello", "receivedAt" => "t", "sizeBytes" => 10,
                                                           "attachments" => [{ "id" => "att", "filename" => "f.pdf",
                                                                               "contentType" => "application/pdf", "contentId" => nil,
                                                                               "isInline" => false, "sizeBytes" => 5,
                                                                               "virusScanStatus" => "Clean" }] })
    message = @mc.messages.get("m1", "x1")
    assert_equal "hello", message.text_body
    assert_equal "f.pdf", message.attachments.first.filename
  end

  def test_send_posts_the_expected_body
    @api.route("POST", "/v1/mailboxes/m1/send", 202, { "outboundSendId" => "o1", "messageId" => "x2", "status" => "queued" })
    result = @mc.send_message("m1", from: "noreply@k7m2x9qd.send.mailcatchr.com", to: "qa@k7m2x9qd.mailcatchr.com", subject: "Hi",
                                    text_body: "Hello")
    assert_equal "queued", result.status
    sent = JSON.parse(last[:body])
    assert_equal "noreply@k7m2x9qd.send.mailcatchr.com", sent["from"]
    assert_nil sent["htmlBody"]
  end

  def test_totp_code
    @api.route("GET", "/v1/totp/t1/code", 200, { "code" => "482910", "expiresAt" => "t", "expiresInSeconds" => 18 })
    assert_equal "482910", @mc.totps.code("t1").code
  end

  def test_download_attachment_returns_the_bytes_untouched
    data = [0x25, 0x50, 0x44, 0x46, 0x00, 0xFF, 0xFE, 0x0A].pack("C*")
    @api.route_raw("GET", "/v1/mailboxes/m1/messages/msg1/attachments/a1", 200, data)

    got = @mc.messages.download_attachment("m1", "msg1", "a1")

    assert_equal data, got
    assert_equal Encoding::BINARY, got.encoding
    assert_equal "Bearer mc_live_test", last[:headers]["authorization"]
  end

  def test_download_of_an_infected_attachment_is_a_403_with_the_error
    @api.route("GET", "/v1/mailboxes/m1/messages/msg1/attachments/a1", 403, { "error" => "attachment_infected" })
    err = assert_raises(Mailcatchr::ApiError) { @mc.messages.download_attachment("m1", "msg1", "a1") }
    assert_equal 403, err.status
    assert_equal({ "error" => "attachment_infected" }, err.body)
  end

  def test_download_of_a_missing_attachment_is_a_404
    err = assert_raises(Mailcatchr::ApiError) { @mc.messages.download_attachment("m1", "msg1", "nope") }
    assert_equal 404, err.status
  end

  def test_errors_carry_status_and_parsed_body
    @api.route("POST", "/v1/workspaces/w1/mailboxes/", 409, { "error" => "plan_max_mailboxes_reached", "limit" => 1 })
    err = assert_raises(Mailcatchr::ApiError) { @mc.mailboxes.create("w1", name: "second") }
    assert_equal 409, err.status
    assert_equal({ "error" => "plan_max_mailboxes_reached", "limit" => 1 }, err.body)
  end

  def test_a_bare_404_is_an_api_error_with_no_body
    err = assert_raises(Mailcatchr::ApiError) { @mc.totps.code("nope") }
    assert_equal 404, err.status
    assert_nil err.body
  end

  def test_build_query_drops_empty_values
    assert_equal "?a=x+y&d=0", Mailcatchr.build_query("a" => "x y", "b" => nil, "c" => "", "d" => 0)
    assert_equal "", Mailcatchr.build_query("a" => nil)
  end

  def test_parse_error_body
    assert_nil Mailcatchr.parse_error_body("")
    assert_equal({ "error" => "x" }, Mailcatchr.parse_error_body('{"error":"x"}'))
    assert_equal "Bad gateway", Mailcatchr.parse_error_body("Bad gateway")
  end
end
