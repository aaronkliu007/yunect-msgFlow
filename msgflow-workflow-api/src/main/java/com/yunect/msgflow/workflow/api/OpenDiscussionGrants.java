package com.yunect.msgflow.workflow.api;

import com.yunect.msgflow.core.api.ChatIdentity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 当前用户明确授权的短期讨论交接，仅授予指定产品及消息范围。 */
public interface OpenDiscussionGrants {
    boolean create(ChatIdentity actor,UUID id,String secret,String clientId,DiscussionLinks.Source source,String editableText);
    Optional<Draft> read(String clientId,String tenantId,UUID id,String secret);
    boolean complete(String clientId,String tenantId,UUID id,String secret,ExternalDiscussionLinks.WorkItem item);
    boolean publish(String clientId,String tenantId,UUID id,String secret,ExternalDiscussionLinks.WorkItem item);
    Optional<DiscussionLinks.Source> source(String tenantId,ExternalDiscussionLinks.WorkItem item);
    record Draft(DiscussionLinks.Source source,List<String> previews,String editableText) { public Draft { previews=List.copyOf(previews); } }
}
