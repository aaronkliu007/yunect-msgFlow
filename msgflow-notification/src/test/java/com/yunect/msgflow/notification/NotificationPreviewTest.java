package com.yunect.msgflow.notification;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NotificationPreviewTest {
    @Test void doesNotReadOrExposeMessageWhenAccessIsDenied() {
        var service = new NotificationPreview((subject, conversation, message) -> Optional.empty());
        var result = service.preview("user", "channel", "message");
        assertTrue(result.isEmpty());
    }
    @Test void readsMessageOnlyAfterCurrentAccessIsGranted() {
        AtomicInteger calls = new AtomicInteger();
        var service = new NotificationPreview((subject, conversation, message) -> calls.getAndIncrement() == 0 ? Optional.of("visible") : Optional.empty());
        assertEquals("visible", service.preview("user", "channel", "message").orElseThrow());
        assertTrue(service.preview("user", "channel", "message").isEmpty());
    }
}
