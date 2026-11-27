package com.yunect.msgflow.core;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ConversationVisibilityTest {
    private final Instant joined = Instant.parse("2026-11-20T10:00:00Z");
    @Test void publicChannelMemberSeesHistoryButNonmemberNeverDoes() {
        assertTrue(ConversationVisibility.canRead(true, true, joined, joined.minusSeconds(1)));
        assertFalse(ConversationVisibility.canRead(false, true, joined, joined.plusSeconds(1)));
    }
    @Test void restrictedHistoryStartsAtMembershipJoin() {
        assertFalse(ConversationVisibility.canRead(true, false, joined, joined.minusNanos(1)));
        assertTrue(ConversationVisibility.canRead(true, false, joined, joined));
    }
    @Test void refusesUnknownTimestamps() {
        assertThrows(NullPointerException.class, () -> ConversationVisibility.canRead(true, false, null, joined));
        assertThrows(NullPointerException.class, () -> ConversationVisibility.canRead(true, false, joined, null));
    }
}
