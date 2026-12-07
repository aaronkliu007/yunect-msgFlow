package com.yunect.msgflow.workflow.api;

import com.yunect.msgflow.core.api.ChatIdentity;
import java.util.List;
import java.util.UUID;

/** Explicit user request; operation ID is also the stable DevFlow item ID. */
public interface DiscussionWorkItems {
    Result create(ChatIdentity actor,Command command);
    Result retryLink(ChatIdentity actor,UUID operationId);
    record Command(UUID operationId,String projectId,String title,String type,String conversationId,List<String> messageIds) {
        public Command { messageIds=messageIds==null?null:List.copyOf(messageIds); }
    }
    enum Stage { CREATED_PENDING, LINKED }
    record Result(UUID workItemId,Stage stage) { }
}
