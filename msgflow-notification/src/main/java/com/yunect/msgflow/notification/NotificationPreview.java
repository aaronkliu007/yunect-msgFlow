package com.yunect.msgflow.notification;

import com.yunect.msgflow.core.api.MessageAccess;
import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.notification.api.MessageNoticePreview;
import java.util.Objects;
import java.util.Optional;

/** Optional notification capability uses the core's public authorization contract. */
public final class NotificationPreview implements MessageNoticePreview {
    private final MessageAccess access;

    public NotificationPreview(MessageAccess access) { this.access = Objects.requireNonNull(access, "access"); }

    @Override
    public Optional<String> preview(ChatIdentity actor, String conversationId, String messageId) {
        Objects.requireNonNull(actor, "actor");
        Objects.requireNonNull(conversationId, "conversationId");
        Objects.requireNonNull(messageId, "messageId");
        return Objects.requireNonNull(access.readVisiblePreview(actor, conversationId, messageId), "core result");
    }
}
