package com.yunect.msgflow.notification.api;

import java.util.Optional;
import com.yunect.msgflow.core.api.ChatIdentity;
/** The core supplies an authorized preview or no content. */
public interface MessageNoticePreview {
    Optional<String> preview(ChatIdentity actor, String conversationId, String messageId);
}
