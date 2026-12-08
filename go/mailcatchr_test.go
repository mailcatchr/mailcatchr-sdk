package mailcatchr

import (
	"context"
	"io"
	"net/http"
	"net/http/httptest"
	"strconv"
	"strings"
	"testing"
)

type seen struct {
	method, path, body string
	headers            http.Header
}

func newServer(t *testing.T, routes map[string][2]string) (*Client, *[]seen) {
	t.Helper()
	var log []seen
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		body, _ := io.ReadAll(r.Body)
		log = append(log, seen{r.Method, r.URL.String(), string(body), r.Header})
		route, ok := routes[r.Method+" "+r.URL.Path]
		if !ok {
			w.WriteHeader(404)
			return
		}
		status, _ := strconv.Atoi(route[0])
		if route[1] != "" {
			w.Header().Set("Content-Type", "application/json")
		}
		w.WriteHeader(status)
		_, _ = w.Write([]byte(route[1]))
	}))
	t.Cleanup(srv.Close)
	return New("mc_live_test", WithBaseURL(srv.URL+"/")), &log
}

func last(l *[]seen) seen { return (*l)[len(*l)-1] }

func TestListMailboxesSendsBearerAndUserAgent(t *testing.T) {
	c, log := newServer(t, map[string][2]string{"GET /v1/mailboxes": {"200", `[{"id":"m1","workspaceId":"w1","groupId":null,"name":"ci","subdomain":"k7m2x9qd","retentionDays":3,"outboundEnabled":false,"dailyInboundUsed":2,"createdAt":"2026-09-20T00:00:00+00:00","future":1}]`}})
	boxes, err := c.ListMailboxes(context.Background())
	if err != nil || len(boxes) != 1 || boxes[0].Subdomain != "k7m2x9qd" {
		t.Fatalf("got %v %v", boxes, err)
	}
	if h := last(log).headers; h.Get("Authorization") != "Bearer mc_live_test" || !strings.HasPrefix(h.Get("User-Agent"), "mailcatchr-sdk-go/") {
		t.Fatalf("headers %v", h)
	}
}

func TestCreateMailboxSendsCamelCaseBody(t *testing.T) {
	c, log := newServer(t, map[string][2]string{"POST /v1/workspaces/w1/mailboxes/": {"201", `{"id":"m2","workspaceId":"w1","name":"pr","subdomain":"pr","retentionDays":7,"outboundEnabled":false,"dailyInboundUsed":0,"createdAt":"x"}`}})
	box, err := c.CreateMailbox(context.Background(), "w1", CreateMailboxRequest{Name: "pr", RetentionDays: Int(7)})
	if err != nil || box.ID != "m2" {
		t.Fatalf("got %v %v", box, err)
	}
	if got := last(log).body; got != `{"name":"pr","retentionDays":7,"groupId":null}` {
		t.Fatalf("body %s", got)
	}
}

func TestAwaitMessageReturnsSummaryAndSendsFilters(t *testing.T) {
	c, log := newServer(t, map[string][2]string{"GET /v1/mailboxes/m1/messages/await": {"200", `{"id":"x1","from":"noreply@acme.dev","to":"alice@k7m2x9qd.mailcatchr.com","subject":"Reset your password","receivedAt":"t","sizeBytes":812,"attachmentCount":0}`}})
	s, err := c.AwaitMessage(context.Background(), "m1", AwaitOptions{To: "alice@k7m2x9qd.mailcatchr.com", Subject: "Reset", TimeoutSeconds: 5})
	if err != nil || s == nil || s.Subject != "Reset your password" {
		t.Fatalf("got %v %v", s, err)
	}
	p := last(log).path
	for _, want := range []string{"to=alice%40k7m2x9qd.mailcatchr.com", "subject=Reset", "timeout=5"} {
		if !strings.Contains(p, want) {
			t.Fatalf("path %s lacks %s", p, want)
		}
	}
	if strings.Contains(p, "from=") || strings.Contains(p, "since=") {
		t.Fatalf("path %s has empty filters", p)
	}
}

func TestAwaitMessageIsNilOn204(t *testing.T) {
	c, _ := newServer(t, map[string][2]string{"GET /v1/mailboxes/m1/messages/await": {"204", ""}})
	s, err := c.AwaitMessage(context.Background(), "m1", AwaitOptions{TimeoutSeconds: 1})
	if err != nil || s != nil {
		t.Fatalf("got %v %v", s, err)
	}
}

func TestGetMessageMapsDetailAndAttachments(t *testing.T) {
	c, _ := newServer(t, map[string][2]string{"GET /v1/mailboxes/m1/messages/x1": {"200", `{"id":"x1","from":"a","to":"b","subject":"s","textBody":"hello","receivedAt":"t","sizeBytes":10,"attachments":[{"id":"att","filename":"f.pdf","contentType":"application/pdf","contentId":null,"isInline":false,"sizeBytes":5,"virusScanStatus":"Clean"}]}`}})
	m, err := c.GetMessage(context.Background(), "m1", "x1")
	if err != nil || *m.TextBody != "hello" || m.Attachments[0].Filename != "f.pdf" {
		t.Fatalf("got %+v %v", m, err)
	}
}

func TestListMessagesPassesPaging(t *testing.T) {
	c, log := newServer(t, map[string][2]string{"GET /v1/mailboxes/m1/messages": {"200", "[]"}})
	if _, err := c.ListMessages(context.Background(), "m1", ListOptions{Limit: 20, Before: "x9"}); err != nil {
		t.Fatal(err)
	}
	if got := last(log).path; got != "/v1/mailboxes/m1/messages?before=x9&limit=20" {
		t.Fatalf("path %s", got)
	}
}

func TestSendPostsTheExpectedBody(t *testing.T) {
	c, log := newServer(t, map[string][2]string{"POST /v1/mailboxes/m1/send": {"202", `{"outboundSendId":"o1","messageId":"x2","status":"queued"}`}})
	r, err := c.Send(context.Background(), "m1", SendRequest{From: "noreply@k7m2x9qd.send.mailcatchr.com", To: "qa@k7m2x9qd.mailcatchr.com", Subject: "Hi", TextBody: String("Hello")})
	if err != nil || r.Status != "queued" {
		t.Fatalf("got %v %v", r, err)
	}
	if b := last(log).body; !strings.Contains(b, `"from":"noreply@k7m2x9qd.send.mailcatchr.com"`) || !strings.Contains(b, `"htmlBody":null`) {
		t.Fatalf("body %s", b)
	}
}

func TestTOTPCode(t *testing.T) {
	c, _ := newServer(t, map[string][2]string{"GET /v1/totp/t1/code": {"200", `{"code":"482910","expiresAt":"t","expiresInSeconds":18}`}})
	code, err := c.TOTPCode(context.Background(), "t1")
	if err != nil || code.Code != "482910" {
		t.Fatalf("got %v %v", code, err)
	}
}

func TestDownloadAttachmentReturnsTheBytesUntouched(t *testing.T) {
	data := string([]byte{0x25, 0x50, 0x44, 0x46, 0x00, 0xff, 0xfe, 0x0a})
	c, log := newServer(t, map[string][2]string{"GET /v1/mailboxes/m1/messages/msg1/attachments/a1": {"200", data}})
	got, err := c.DownloadAttachment(context.Background(), "m1", "msg1", "a1")
	if err != nil || string(got) != data {
		t.Fatalf("got %v %v", got, err)
	}
	if h := last(log).headers; h.Get("Authorization") != "Bearer mc_live_test" {
		t.Fatalf("headers %v", h)
	}
}

func TestDownloadOfAnInfectedAttachmentIsA403WithTheError(t *testing.T) {
	c, _ := newServer(t, map[string][2]string{"GET /v1/mailboxes/m1/messages/msg1/attachments/a1": {"403", `{"error":"attachment_infected"}`}})
	got, err := c.DownloadAttachment(context.Background(), "m1", "msg1", "a1")
	if got != nil || !IsStatus(err, 403) {
		t.Fatalf("got %v %v", got, err)
	}
	if body := err.(*APIError).Body.(map[string]any); body["error"] != "attachment_infected" {
		t.Fatalf("body %v", body)
	}
}

func TestDownloadOfAMissingAttachmentIsA404(t *testing.T) {
	c, _ := newServer(t, map[string][2]string{})
	if _, err := c.DownloadAttachment(context.Background(), "m1", "msg1", "nope"); !IsStatus(err, 404) {
		t.Fatalf("err %v", err)
	}
}

func TestErrorsCarryStatusAndParsedBody(t *testing.T) {
	c, _ := newServer(t, map[string][2]string{"POST /v1/workspaces/w1/mailboxes/": {"409", `{"error":"plan_max_mailboxes_reached","limit":1}`}})
	_, err := c.CreateMailbox(context.Background(), "w1", CreateMailboxRequest{Name: "second"})
	if !IsStatus(err, 409) {
		t.Fatalf("err %v", err)
	}
	body := err.(*APIError).Body.(map[string]any)
	if body["error"] != "plan_max_mailboxes_reached" || body["limit"] != float64(1) {
		t.Fatalf("body %v", body)
	}
}

func TestBare404IsAnAPIErrorWithNoBody(t *testing.T) {
	c, _ := newServer(t, map[string][2]string{})
	_, err := c.TOTPCode(context.Background(), "nope")
	if !IsStatus(err, 404) || err.(*APIError).Body != nil {
		t.Fatalf("err %v", err)
	}
}

func TestParseErrorBody(t *testing.T) {
	if parseErrorBody(nil) != nil || parseErrorBody([]byte("Bad gateway")) != "Bad gateway" {
		t.Fatal("text/empty handling")
	}
	if m := parseErrorBody([]byte(`{"error":"x"}`)).(map[string]any); m["error"] != "x" {
		t.Fatal("json handling")
	}
}
