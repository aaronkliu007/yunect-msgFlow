package com.yunect.msgflow.workflow.api;

import com.yunect.msgflow.core.api.ChatIdentity;
import java.util.Optional;

/** 卡片内容必须按当前访问者实时授权读取。 */
public interface WorkItemCards {
    Optional<Publication> publish(ChatIdentity actor, DiscussionLinks.WorkItem item);
    Optional<Card> read(ChatIdentity actor, String conversationId, String messageId);
    enum Status { PENDING, PUBLISHED }
    record Publication(String messageId, Status status) { }
    record Details(String title, String type) { }
    record Card(boolean restricted, DiscussionLinks.WorkItem item, Details details) { }
    @FunctionalInterface interface DetailsReader {
        Optional<Details> read(ChatIdentity actor, DiscussionLinks.WorkItem item);
    }
}
