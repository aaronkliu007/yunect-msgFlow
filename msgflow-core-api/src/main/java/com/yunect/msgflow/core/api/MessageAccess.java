package com.yunect.msgflow.core.api;

import java.util.Optional;

/** Core owns both the authorization check and the retrieval of a visible preview. */
@FunctionalInterface
public interface MessageAccess {
    Optional<String> readVisiblePreview(ChatIdentity actor, String conversationId, String messageId);
}
