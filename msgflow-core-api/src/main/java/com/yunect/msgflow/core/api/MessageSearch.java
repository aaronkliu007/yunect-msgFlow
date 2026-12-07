package com.yunect.msgflow.core.api;

import java.time.Instant;
import java.util.List;

/** Search only message content visible to the current member. */
public interface MessageSearch {
    record Entry(String conversationId,String messageId,String senderSubjectId,Instant createdAt,String content) {}
    record Cursor(Instant createdAt,String conversationId,String messageId) {}
    List<Entry> searchVisibleMessages(ChatIdentity actor,String keyword,int limit,Cursor after);
}
