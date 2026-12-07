package com.yunect.msgflow.workflow.api;

import com.yunect.msgflow.core.api.ChatIdentity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Trusted identity comes from authentication; both source and work item remain independently authorized. */
public interface DiscussionLinks {
    boolean link(ChatIdentity actor, WorkItem item, Source source);
    Optional<Source> source(ChatIdentity actor, WorkItem item);
    record WorkItem(String projectId, UUID workItemId) { }
    record Source(String conversationId, List<String> messageIds) {
        public Source { messageIds = List.copyOf(messageIds); }
    }
}
