package io.huahill.jfoundry.infrastructure.schema;

/// Standard capability identifiers for framework-owned database schemas.
public final class SchemaCapabilities {

    public static final String WORKFLOW = "workflow";
    public static final String OUTBOX = "outbox";
    public static final String INBOX = "inbox";
    public static final String IDEMPOTENCY = "idempotency";

    private SchemaCapabilities() {
    }
}
