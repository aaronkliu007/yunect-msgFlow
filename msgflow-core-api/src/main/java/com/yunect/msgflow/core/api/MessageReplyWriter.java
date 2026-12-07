package com.yunect.msgflow.core.api;
import java.util.Optional;
/** Reply creation checks the current visibility of its original message. */
public interface MessageReplyWriter {
 Optional<MessageWriter.Receipt> sendReply(ChatIdentity actor,String conversationId,String messageId,String content,String replyTo);
}
