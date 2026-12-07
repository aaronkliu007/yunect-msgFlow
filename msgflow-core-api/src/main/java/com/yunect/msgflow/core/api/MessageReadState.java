package com.yunect.msgflow.core.api;

import java.util.OptionalLong;
import java.util.List;
import java.util.Map;

/** Per-member reading position, scoped to the current membership period. */
public interface MessageReadState {
    OptionalLong unreadCount(ChatIdentity actor, String conversationId);
    Map<String,Long> unreadCounts(ChatIdentity actor, List<String> conversationIds);
    boolean markRead(ChatIdentity actor, String conversationId, String messageId);
}
