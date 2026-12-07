package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.MessageSelectionAccess;
import com.yunect.msgflow.workflow.api.DiscussionLinks.Source;
import com.yunect.msgflow.workflow.api.ExternalObjectDiscussionLinks;
import java.util.Objects;
import java.util.Optional;

/** Target authorization belongs to the application adapter; message access belongs to MsgFlow. */
final class ExternalObjectDiscussionLinkService implements ExternalObjectDiscussionLinks {
    private final JdbcExternalObjectDiscussionStore store;
    private final MessageSelectionAccess messages;
    ExternalObjectDiscussionLinkService(JdbcExternalObjectDiscussionStore store,MessageSelectionAccess messages) { this.store=Objects.requireNonNull(store);this.messages=Objects.requireNonNull(messages); }
    public boolean link(ChatIdentity actor,Target target,Source source) {
        var item=target(target);if(!visible(actor,source))return false;store.put(actor,item,source);return true;
    }
    public Optional<Source> source(ChatIdentity actor,Target target) { return store.find(actor,target(target)).filter(source->visible(actor,source)); }
    private boolean visible(ChatIdentity actor,Source source) {
        if(source==null || source.messageIds()==null || source.messageIds().isEmpty() || source.messageIds().size()>20 || source.conversationId()==null || source.conversationId().isBlank() || source.messageIds().stream().anyMatch(x->x==null || x.isBlank()) || new java.util.HashSet<>(source.messageIds()).size()!=source.messageIds().size()) throw new IllegalArgumentException("Invalid source");
        var result=Objects.requireNonNull(messages.readVisiblePreviews(actor,source.conversationId(),source.messageIds()));
        return result.isPresent() && result.get().size()==source.messageIds().size() && result.get().stream().allMatch(Objects::nonNull);
    }
    private static JdbcExternalObjectDiscussionStore.Target target(Target target) { Objects.requireNonNull(target);return new JdbcExternalObjectDiscussionStore.Target(target.origin(),target.tenant(),target.project(),target.type(),target.id()); }
}
