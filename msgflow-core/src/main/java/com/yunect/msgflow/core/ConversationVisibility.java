package com.yunect.msgflow.core;

import java.time.Instant;
import java.util.Objects;

/** Decides history visibility after membership is established by the authoritative store. */
public final class ConversationVisibility {
    private ConversationVisibility() { }

    public static boolean canRead(boolean currentMember, boolean historyVisible, Instant joinedAt, Instant messageAt) {
        Objects.requireNonNull(joinedAt, "joinedAt");
        Objects.requireNonNull(messageAt, "messageAt");
        return currentMember && (historyVisible || !messageAt.isBefore(joinedAt));
    }
}
