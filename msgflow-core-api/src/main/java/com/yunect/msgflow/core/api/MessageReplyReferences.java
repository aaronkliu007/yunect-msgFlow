package com.yunect.msgflow.core.api;
import java.util.List;
/** Unavailable original messages have no target identifier or content. */
public interface MessageReplyReferences {
 record Reference(String messageId,String targetMessageId,String content,String senderSubjectId) {}
 List<Reference> visibleReplyReferences(ChatIdentity actor,String conversationId,List<String> messageIds);
}
