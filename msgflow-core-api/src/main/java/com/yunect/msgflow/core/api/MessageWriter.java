package com.yunect.msgflow.core.api;

import java.time.Instant;
import java.util.Optional;

/** Actor must be derived from a verified employee identity; request IDs identify retries. */
public interface MessageWriter {
    Optional<Receipt> send(ChatIdentity actor, String conversationId, String messageId, String content);
    record Receipt(String messageId, Instant createdAt) { }
}
