package com.yunect.msgflow.notification;

import com.yunect.msgflow.core.api.ChatIdentity;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NotificationPreviewTest {
    @Test void doesNotReadOrExposeMessageWhenAccessIsDenied() {
        var service = new NotificationPreview((subject, conversation, message) -> Optional.empty());
        var result = service.preview(identity("user"), "channel", "message");
        assertTrue(result.isEmpty());
    }
    @Test void readsMessageOnlyAfterCurrentAccessIsGranted() {
        AtomicInteger calls = new AtomicInteger();
        var service = new NotificationPreview((subject, conversation, message) -> calls.getAndIncrement() == 0 ? Optional.of("visible") : Optional.empty());
        assertEquals("visible", service.preview(identity("user"), "channel", "message").orElseThrow());
        assertTrue(service.preview(identity("user"), "channel", "message").isEmpty());
    }
    private static ChatIdentity identity(String subject) { return new ChatIdentity("https://identity.example.test", "tenant-a", subject); }
}
