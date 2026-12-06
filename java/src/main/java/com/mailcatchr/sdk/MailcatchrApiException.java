package com.mailcatchr.sdk;

/** A non-2xx answer from the API. {@code body} is the parsed JSON node, the raw text, or null. */
public final class MailcatchrApiException extends RuntimeException {
    private final int status;
    private final Object body;

    public MailcatchrApiException(int status, Object body) {
        super("mailcatchr API " + status);
        this.status = status;
        this.body = body;
    }

    public int status() {
        return status;
    }

    public Object body() {
        return body;
    }
}
