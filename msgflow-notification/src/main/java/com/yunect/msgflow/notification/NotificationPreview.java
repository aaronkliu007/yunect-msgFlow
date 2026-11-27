package com.yunect.msgflow.notification;

import com.yunect.msgflow.core.api.MessageAccess;
import com.yunect.msgflow.notification.api.MessageNoticePreview;
import java.util.Objects;
import java.util.Optional;

/** Optional notification capability uses the core's public authorization contract. */
public final class NotificationPreview implements MessageNoticePreview {
    private final MessageAccess access;

    public NotificationPreview(MessageAccess access) { this.access = Objects.requireNonNull(access, "access"); }

    @Override
    public Optional<String> preview(String subjectId, String conversationId, String messageId) {
        Objects.requireNonNull(subjectId, "subjectId");
        Objects.requireNonNull(conversationId, "conversationId");
        Objects.requireNonNull(messageId, "messageId");
        return Objects.requireNonNull(access.readVisiblePreview(subjectId, conversationId, messageId), "core result");
    }
}
