package com.yunect.msgflow.workflow.api;

import java.util.List;
import com.yunect.msgflow.core.api.ChatIdentity;

/** Subject must come from a trusted authenticated context, not from request input. */
@FunctionalInterface
public interface DiscussionDrafts {
    Draft prepare(ChatIdentity actor, String conversationId, List<String> messageIds);

    record Source(String messageId, String preview) { }
    record Draft(String conversationId, List<Source> sources, String editableText, boolean truncated) {
        public Draft { sources = List.copyOf(sources); }
        public Draft(String conversationId, List<Source> sources, String editableText) { this(conversationId,sources,editableText,false); }
    }
}
