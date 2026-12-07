package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.MessageSelectionAccess;
import com.yunect.msgflow.workflow.api.DiscussionLinks;
import com.yunect.msgflow.workflow.api.WorkItemAuthorization;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;

/** Re-authorizes both ends on every operation; never stores message contents. */
public final class DiscussionLinkService implements DiscussionLinks {
    private final JdbcDiscussionLinkStore store;
    private final MessageSelectionAccess messages;
    private final WorkItemAuthorization workItems;
    public DiscussionLinkService(JdbcDiscussionLinkStore store, MessageSelectionAccess messages, WorkItemAuthorization workItems) {
        this.store=Objects.requireNonNull(store);this.messages=Objects.requireNonNull(messages);this.workItems=Objects.requireNonNull(workItems);
    }
    @Override public boolean link(ChatIdentity actor, WorkItem item, Source source) {
        validate(actor,item,source);
        if(!workItems.canRead(actor,item) || !workItems.canLink(actor,item) || !visible(actor,source)) return false;
        store.put(actor,item,source);return true;
    }
    @Override public Optional<Source> source(ChatIdentity actor, WorkItem item) {
        validateItem(actor,item);
        if(!workItems.canRead(actor,item))return Optional.empty();
        return store.find(actor,item).filter(source->visible(actor,source));
    }
    private boolean visible(ChatIdentity actor, Source source) {
        var previews=Objects.requireNonNull(messages.readVisiblePreviews(actor,source.conversationId(),source.messageIds()));
        return previews.isPresent() && previews.get().size()==source.messageIds().size() && previews.get().stream().allMatch(Objects::nonNull);
    }
    private static void validate(ChatIdentity actor, WorkItem item, Source source) {
        validateItem(actor,item);
        if(source==null)throw new IllegalArgumentException("Invalid source");
        text(source.conversationId());
        if(source.messageIds().isEmpty()||source.messageIds().size()>20||new HashSet<>(source.messageIds()).size()!=source.messageIds().size())throw new IllegalArgumentException("Invalid selection");
        source.messageIds().forEach(DiscussionLinkService::text);
    }
    private static void validateItem(ChatIdentity actor,WorkItem item) {
        Objects.requireNonNull(actor,"actor");if(item==null||item.workItemId()==null)throw new IllegalArgumentException("Invalid work item");text(item.projectId());
    }
    private static void text(String value) {
        if(value==null||value.isBlank()||value.length()>128||value.chars().anyMatch(Character::isISOControl))throw new IllegalArgumentException("Invalid identifier");
    }
}
