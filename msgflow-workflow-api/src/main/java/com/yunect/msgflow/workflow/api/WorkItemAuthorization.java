package com.yunect.msgflow.workflow.api;

import com.yunect.msgflow.core.api.ChatIdentity;

/** Implementations must verify the same employee against DevFlow's current permissions. */
public interface WorkItemAuthorization {
    boolean canRead(ChatIdentity actor, DiscussionLinks.WorkItem item);
    boolean canLink(ChatIdentity actor, DiscussionLinks.WorkItem item);
}
