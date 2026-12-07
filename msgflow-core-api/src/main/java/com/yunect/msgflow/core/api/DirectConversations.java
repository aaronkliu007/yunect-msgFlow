package com.yunect.msgflow.core.api;

import java.util.Optional;

/** 当前身份必须来自认证上下文；目标资格由可信目录确认。 */
public interface DirectConversations {
    Optional<String> open(ChatIdentity actor, String targetSubjectId);
}
