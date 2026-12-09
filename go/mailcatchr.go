// Package mailcatchr is a hand-written client over the mailcatchr v1 public
// API, mirroring the TypeScript SDK: mailboxes (list, create), messages
// (list, get, await), send, and TOTP codes. Standard library only.
package mailcatchr

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strconv"
	"strings"
	"time"
)

const (
	// DefaultBaseURL is the production API host.
	DefaultBaseURL = "https://api.mailcatchr.com"
	userAgent      = "mailcatchr-sdk-go/1.1.1"
)

// APIError is a non-2xx answer from the API. Body is the parsed JSON, the raw
// text, or nil when the response had no body.
type APIError struct {
	Status int
	Body   any
}

func (e *APIError) Error() string { return fmt.Sprintf("mailcatchr API %d", e.Status) }

// Client talks to one API host with one key. Zero value is not usable; use New.
type Client struct {
	apiKey  string
	baseURL string
	http    *http.Client
}

// Option configures a Client.
type Option func(*Client)

// WithBaseURL targets another host, for example a local stack.
func WithBaseURL(u string) Option { return func(c *Client) { c.baseURL = strings.TrimRight(u, "/") } }

// WithHTTPClient replaces the underlying HTTP client.
func WithHTTPClient(h *http.Client) Option { return func(c *Client) { c.http = h } }

// New returns a client for the given API key.
func New(apiKey string, opts ...Option) *Client {
	c := &Client{apiKey: apiKey, baseURL: DefaultBaseURL, http: &http.Client{Timeout: 30 * time.Second}}
	for _, o := range opts {
		o(c)
	}
	return c
}

// ListMailboxes returns every mailbox the key can read.
func (c *Client) ListMailboxes(ctx context.Context) ([]Mailbox, error) {
	var out []Mailbox
	err := c.do(ctx, http.MethodGet, "/v1/mailboxes", nil, 0, &out)
	return out, err
}

// CreateMailbox creates a catchall mailbox in the workspace.
func (c *Client) CreateMailbox(ctx context.Context, workspaceID string, req CreateMailboxRequest) (*Mailbox, error) {
	var out Mailbox
	if err := c.do(ctx, http.MethodPost, "/v1/workspaces/"+workspaceID+"/mailboxes/", req, 0, &out); err != nil {
		return nil, err
	}
	return &out, nil
}

// ListMessages returns message summaries, newest first.
func (c *Client) ListMessages(ctx context.Context, mailboxID string, opts ListOptions) ([]MessageSummary, error) {
	q := url.Values{}
	if opts.Limit > 0 {
		q.Set("limit", strconv.Itoa(opts.Limit))
	}
	if opts.Before != "" {
		q.Set("before", opts.Before)
	}
	var out []MessageSummary
	err := c.do(ctx, http.MethodGet, "/v1/mailboxes/"+mailboxID+"/messages"+encode(q), nil, 0, &out)
	return out, err
}

// GetMessage returns the full message.
func (c *Client) GetMessage(ctx context.Context, mailboxID, messageID string) (*MessageDetail, error) {
	var out MessageDetail
	if err := c.do(ctx, http.MethodGet, "/v1/mailboxes/"+mailboxID+"/messages/"+messageID, nil, 0, &out); err != nil {
		return nil, err
	}
	return &out, nil
}

// DownloadAttachment returns one attachment's bytes. The attachment ID comes
// from the message's Attachments. An attachment the virus scan flagged is
// refused with a 403.
func (c *Client) DownloadAttachment(ctx context.Context, mailboxID, messageID, attachmentID string) ([]byte, error) {
	path := "/v1/mailboxes/" + mailboxID + "/messages/" + messageID + "/attachments/" + attachmentID
	status, raw, err := c.send(ctx, http.MethodGet, path, nil, 0, "*/*")
	if err != nil {
		return nil, err
	}
	if status < 200 || status >= 300 {
		return nil, &APIError{Status: status, Body: parseErrorBody(raw)}
	}
	return raw, nil
}

// AwaitMessage long-polls until a message matching every filter arrives. It
// returns nil, nil when the server's timeout fires first.
func (c *Client) AwaitMessage(ctx context.Context, mailboxID string, opts AwaitOptions) (*MessageSummary, error) {
	timeout := opts.TimeoutSeconds
	if timeout <= 0 {
		timeout = 30
	}
	q := url.Values{}
	set := func(k, v string) {
		if v != "" {
			q.Set(k, v)
		}
	}
	set("subject", opts.Subject)
	set("from", opts.From)
	set("to", opts.To)
	set("since", opts.Since)
	q.Set("timeout", strconv.Itoa(timeout))
	var out MessageSummary
	// The server holds the connection for up to timeout seconds; leave headroom for the round trip.
	found, err := c.doMaybe(ctx, http.MethodGet, "/v1/mailboxes/"+mailboxID+"/messages/await"+encode(q), nil, time.Duration(timeout+15)*time.Second, &out)
	if err != nil || !found {
		return nil, err
	}
	return &out, nil
}

// Send queues an outbound email from the mailbox.
func (c *Client) Send(ctx context.Context, mailboxID string, req SendRequest) (*SendResult, error) {
	var out SendResult
	if err := c.do(ctx, http.MethodPost, "/v1/mailboxes/"+mailboxID+"/send", req, 0, &out); err != nil {
		return nil, err
	}
	return &out, nil
}

// TOTPCode returns the current code for a stored authenticator.
func (c *Client) TOTPCode(ctx context.Context, totpID string) (*TOTPCode, error) {
	var out TOTPCode
	if err := c.do(ctx, http.MethodGet, "/v1/totp/"+totpID+"/code", nil, 0, &out); err != nil {
		return nil, err
	}
	return &out, nil
}

func (c *Client) do(ctx context.Context, method, path string, body any, perCall time.Duration, out any) error {
	_, err := c.doMaybe(ctx, method, path, body, perCall, out)
	return err
}

// doMaybe performs the request; found is false on 204.
func (c *Client) doMaybe(ctx context.Context, method, path string, body any, perCall time.Duration, out any) (found bool, err error) {
	status, raw, err := c.send(ctx, method, path, body, perCall, "application/json")
	if err != nil {
		return false, err
	}
	if status == http.StatusNoContent {
		return false, nil
	}
	if status < 200 || status >= 300 {
		return false, &APIError{Status: status, Body: parseErrorBody(raw)}
	}
	if len(raw) == 0 {
		return false, nil
	}
	if err := json.Unmarshal(raw, out); err != nil {
		return false, err
	}
	return true, nil
}

// send performs the request and returns the status with the whole body.
func (c *Client) send(ctx context.Context, method, path string, body any, perCall time.Duration, accept string) (int, []byte, error) {
	var reader io.Reader
	if body != nil {
		buf, err := json.Marshal(body)
		if err != nil {
			return 0, nil, err
		}
		reader = bytes.NewReader(buf)
	}
	if perCall > 0 {
		var cancel context.CancelFunc
		ctx, cancel = context.WithTimeout(ctx, perCall)
		defer cancel()
	}
	req, err := http.NewRequestWithContext(ctx, method, c.baseURL+path, reader)
	if err != nil {
		return 0, nil, err
	}
	req.Header.Set("Authorization", "Bearer "+c.apiKey)
	req.Header.Set("Accept", accept)
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("User-Agent", userAgent)

	res, err := c.http.Do(req)
	if err != nil {
		return 0, nil, err
	}
	defer res.Body.Close()
	raw, err := io.ReadAll(res.Body)
	if err != nil {
		return 0, nil, err
	}
	return res.StatusCode, raw, nil
}

// parseErrorBody returns JSON when it parses, the text otherwise, nil when empty.
func parseErrorBody(raw []byte) any {
	if len(raw) == 0 {
		return nil
	}
	var v any
	if err := json.Unmarshal(raw, &v); err != nil {
		return string(raw)
	}
	return v
}

func encode(q url.Values) string {
	if len(q) == 0 {
		return ""
	}
	return "?" + q.Encode()
}

// IsStatus reports whether err is an APIError with the given status.
func IsStatus(err error, status int) bool {
	var apiErr *APIError
	return errors.As(err, &apiErr) && apiErr.Status == status
}
