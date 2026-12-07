package com.yunect.msgflow.workflow.api;

import com.yunect.msgflow.core.api.ChatIdentity;

/** Target system must authorize the employee and deduplicate identical calls by item ID. */
@FunctionalInterface
public interface WorkItemCreator {
    void create(ChatIdentity actor,DiscussionLinks.WorkItem item,String title,String type);
}
