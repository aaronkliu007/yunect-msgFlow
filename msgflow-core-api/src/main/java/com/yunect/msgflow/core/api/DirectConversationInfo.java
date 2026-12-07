package com.yunect.msgflow.core.api;

import java.util.Optional;

/** 返回当前会话成员有权看到的单聊对象名称。 */
public interface DirectConversationInfo {
    Optional<Display> describe(ChatIdentity actor,String conversationId);
    record Display(String subjectId,String displayName,boolean enabled) { }
}
