package com.yunect.msgflow.core.api;

import java.util.List;

/** Sender profiles only for messages visible in the current conversation. */
public interface VisibleMessageSenders {
    record Sender(String subjectId,String displayName,Boolean enabled) {}
    List<Sender> visibleSenders(ChatIdentity actor,String conversationId,List<String> subjectIds);
}
