package com.yunect.msgflow.core.api;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Authorized, newest-first conversation history. Empty optional means no active membership. */
public interface MessageHistory {
    Optional<List<Entry>> listVisibleMessages(ChatIdentity actor, String conversationId, int limit, Cursor before);
    record Entry(String messageId, String senderSubjectId, Instant createdAt, String content) { }
    record Cursor(Instant createdAt, String messageId) { }
}
