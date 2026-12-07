package com.yunect.msgflow.core.api;

import java.time.Instant;
import java.util.List;

/** Recent activity visible to the current member; no message content is exposed. */
public interface RecentConversations {
    record Entry(String conversationId, Instant activityAt) {}
    record Cursor(Instant activityAt, String conversationId) {}
    List<Entry> listRecentConversations(ChatIdentity actor, int limit, Cursor after);
}
