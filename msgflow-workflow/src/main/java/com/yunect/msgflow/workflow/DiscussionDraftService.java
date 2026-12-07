package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.MessageSelectionAccess;
import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.DiscussionDrafts;
import com.yunect.msgflow.workflow.api.SelectionUnavailableException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Prepares a user-editable draft; never sends or creates a business object. */
public final class DiscussionDraftService implements DiscussionDrafts {
    private final MessageSelectionAccess messages;
    public DiscussionDraftService(MessageSelectionAccess messages) { this.messages = Objects.requireNonNull(messages); }

    @Override public Draft prepare(ChatIdentity actor, String conversationId, List<String> messageIds) {
        Objects.requireNonNull(actor, "actor"); validate(conversationId);
        if (messageIds == null || messageIds.isEmpty() || messageIds.size() > 20) throw new IllegalArgumentException("Invalid selection");
        messageIds.forEach(DiscussionDraftService::validate);
        if (new HashSet<>(messageIds).size() != messageIds.size()) throw new IllegalArgumentException("Duplicate selection");
        var ids = List.copyOf(messageIds);
        var previews = Objects.requireNonNull(messages.readVisiblePreviews(actor, conversationId, ids), "selection result")
                .orElseThrow(SelectionUnavailableException::new);
        if (previews.size() != ids.size()) throw new IllegalStateException("Invalid selection result");
        var sources = new ArrayList<Source>();
        int length = 0;
        for (int i = 0; i < ids.size(); i++) {
            String preview = previews.get(i);
            if (preview == null || preview.length() > 1000 || (length += preview.length()) > 20000) throw new IllegalStateException("Invalid selection result");
            sources.add(new Source(ids.get(i), preview));
        }
        String text=String.join("\n\n",previews);boolean truncated=text.length()>16384;
        if(truncated){int end=16384;if(Character.isHighSurrogate(text.charAt(end-1))&&Character.isLowSurrogate(text.charAt(end)))end--;text=text.substring(0,end);}
        return new Draft(conversationId,sources,text,truncated);
    }
    private static void validate(String id) {
        if (id == null || id.isBlank() || id.length() > 128 || id.chars().anyMatch(Character::isISOControl)) throw new IllegalArgumentException("Invalid identifier");
    }
}
