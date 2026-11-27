package com.yunect.msgflow.notification.api;

import java.util.Optional;
/** The core supplies an authorized preview or no content. */
public interface MessageNoticePreview {
    Optional<String> preview(String subjectId, String conversationId, String messageId);
}
