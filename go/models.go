package mailcatchr

// Mailbox is a catchall inbox with its own subdomain.
type Mailbox struct {
	ID               string  `json:"id"`
	WorkspaceID      string  `json:"workspaceId"`
	GroupID          *string `json:"groupId"`
	Name             string  `json:"name"`
	Subdomain        string  `json:"subdomain"`
	RetentionDays    int     `json:"retentionDays"`
	OutboundEnabled  bool    `json:"outboundEnabled"`
	DailyInboundUsed int     `json:"dailyInboundUsed"`
	CreatedAt        string  `json:"createdAt"`
}

// CreateMailboxRequest creates a mailbox; only Name is required.
type CreateMailboxRequest struct {
	Name          string  `json:"name"`
	RetentionDays *int    `json:"retentionDays"`
	GroupID       *string `json:"groupId"`
}

// MessageSummary is a message without its bodies.
type MessageSummary struct {
	ID              string `json:"id"`
	From            string `json:"from"`
	To              string `json:"to"`
	Subject         string `json:"subject"`
	ReceivedAt      string `json:"receivedAt"`
	SizeBytes       int64  `json:"sizeBytes"`
	AttachmentCount int    `json:"attachmentCount"`
}

// MessageAttachment describes one attachment.
type MessageAttachment struct {
	ID              string  `json:"id"`
	Filename        string  `json:"filename"`
	ContentType     string  `json:"contentType"`
	ContentID       *string `json:"contentId"`
	IsInline        bool    `json:"isInline"`
	SizeBytes       int64   `json:"sizeBytes"`
	VirusScanStatus string  `json:"virusScanStatus"`
}

// MessageDetail is the full message.
type MessageDetail struct {
	ID           string              `json:"id"`
	From         string              `json:"from"`
	To           string              `json:"to"`
	Cc           *string             `json:"cc"`
	Bcc          *string             `json:"bcc"`
	ReplyTo      *string             `json:"replyTo"`
	Subject      string              `json:"subject"`
	TextBody     *string             `json:"textBody"`
	HTMLBody     *string             `json:"htmlBody"`
	HeadersJSON  *string             `json:"headersJson"`
	SPFResult    *string             `json:"spfResult"`
	EnvelopeFrom *string             `json:"envelopeFrom"`
	RemoteIP     *string             `json:"remoteIp"`
	ReceivedAt   string              `json:"receivedAt"`
	SizeBytes    int64               `json:"sizeBytes"`
	Attachments  []MessageAttachment `json:"attachments"`
}

// ListOptions pages a message list.
type ListOptions struct {
	Limit  int
	Before string
}

// AwaitOptions filters AwaitMessage. All optional, case-insensitive substring matches.
type AwaitOptions struct {
	To      string
	Subject string
	From    string
	// Since is ISO 8601; messages received at or after it are eligible.
	Since string
	// TimeoutSeconds is 1 to 60; zero means 30.
	TimeoutSeconds int
}

// SendRequest is an outbound email.
type SendRequest struct {
	From     string  `json:"from"`
	To       string  `json:"to"`
	Cc       *string `json:"cc"`
	Bcc      *string `json:"bcc"`
	ReplyTo  *string `json:"replyTo"`
	Subject  string  `json:"subject"`
	TextBody *string `json:"textBody"`
	HTMLBody *string `json:"htmlBody"`
}

// SendResult acknowledges a queued send.
type SendResult struct {
	OutboundSendID string `json:"outboundSendId"`
	MessageID      string `json:"messageId"`
	Status         string `json:"status"`
}

// TOTPCode is the current code for an authenticator.
type TOTPCode struct {
	Code             string `json:"code"`
	ExpiresAt        string `json:"expiresAt"`
	ExpiresInSeconds int    `json:"expiresInSeconds"`
}

// String returns a pointer to s, for optional request fields.
func String(s string) *string { return &s }

// Int returns a pointer to i, for optional request fields.
func Int(i int) *int { return &i }
