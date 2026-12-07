package com.yunect.msgflow.core.api;

import java.util.List;
import java.util.Optional;

/** Message context remains scoped to the caller's current conversation membership. */
public interface MessageContext {
    record Window(List<MessageHistory.Entry> items,boolean hasOlder,boolean hasNewer) {}
    Optional<List<MessageHistory.Entry>> visibleMessageDetails(ChatIdentity actor,String conversationId,List<String> messageIds);
    Optional<Window> aroundVisibleMessage(ChatIdentity actor,String conversationId,String messageId,int eachSide);
    Optional<List<MessageHistory.Entry>> listVisibleMessagesAfter(ChatIdentity actor,String conversationId,int limit,MessageHistory.Cursor after);
}
