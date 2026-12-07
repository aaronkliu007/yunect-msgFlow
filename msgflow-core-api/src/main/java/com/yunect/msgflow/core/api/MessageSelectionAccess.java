package com.yunect.msgflow.core.api;

import java.util.List;
import java.util.Optional;

/** Core checks a selection together and returns every visible preview in input order, or none. */
@FunctionalInterface
public interface MessageSelectionAccess {
    Optional<List<String>> readVisiblePreviews(ChatIdentity actor, String conversationId, List<String> messageIds);
}
