package com.yunect.msgflow.core.api;

/** A request identifier was previously used for a different message. */
public final class MessageConflictException extends IllegalStateException {
    public MessageConflictException() { super("Message identifier conflict"); }
}
