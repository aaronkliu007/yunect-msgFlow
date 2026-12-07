package com.yunect.msgflow.workflow.api;

import com.yunect.msgflow.core.api.ChatIdentity;

/** 由目标产品按当前用户的独立授权判断，不能由消息产品代替判断。 */
public interface ExternalWorkItemAuthorization {
    boolean canRead(ChatIdentity actor,ExternalDiscussionLinks.WorkItem item);
    boolean canLink(ChatIdentity actor,ExternalDiscussionLinks.WorkItem item);
}
