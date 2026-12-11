package com.yunect.msgflow.core.api;

import java.util.OptionalLong;
import java.util.List;
import java.util.Map;
import java.time.Instant;

/** Per-member reading position, scoped to the current membership period. */
public interface MessageReadState {
    record UnreadConversation(String conversationId, long count, Instant latestAt) {}
    OptionalLong unreadCount(ChatIdentity actor, String conversationId);
    Map<String,Long> unreadCounts(ChatIdentity actor, List<String> conversationIds);
    List<UnreadConversation> unreadConversations(ChatIdentity actor, int limit, Instant before, String afterConversation);
    boolean markRead(ChatIdentity actor, String conversationId, String messageId);
}
