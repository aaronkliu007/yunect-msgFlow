package com.yunect.msgflow.core.api;

import java.util.List;
import java.util.Optional;

/** Group messages and their selected recipients must be persisted atomically. */
public interface MessageMentionWriter {
    Optional<MessageWriter.Receipt> sendMention(ChatIdentity actor, String conversationId, String messageId,
                                                 String content, String replyTo, List<String> recipients);
}
