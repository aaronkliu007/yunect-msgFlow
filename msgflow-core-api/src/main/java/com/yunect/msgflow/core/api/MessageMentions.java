package com.yunect.msgflow.core.api;

import java.time.Instant;
import java.util.List;

public interface MessageMentions {
    record Cursor(Instant createdAt,String conversationId,String messageId) { }
    record Entry(String conversationId,String messageId,Instant createdAt,String senderSubjectId,String content,boolean read) { }
    long unreadCount(ChatIdentity actor);
    List<Entry> list(ChatIdentity actor,int limit,Cursor before);
}
