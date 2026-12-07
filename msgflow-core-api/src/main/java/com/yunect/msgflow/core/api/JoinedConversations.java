package com.yunect.msgflow.core.api;

import java.util.List;

/** Only conversations with an active membership for the authenticated identity. */
public interface JoinedConversations {
    List<String> listJoinedConversations(ChatIdentity actor, int limit, String afterConversationId);
}
