package com.yunect.msgflow.workflow.api;

import com.yunect.msgflow.core.api.ChatIdentity;
import java.util.Optional;
import java.util.UUID;

/** 工作项身份独立于消息产品的租户与用户身份。 */
public interface ExternalDiscussionLinks {
    boolean link(ChatIdentity actor,WorkItem item,DiscussionLinks.Source source);
    Optional<DiscussionLinks.Source> source(ChatIdentity actor,WorkItem item);
    record WorkItem(String productOrigin,String tenantId,String projectId,UUID workItemId) { }
}
