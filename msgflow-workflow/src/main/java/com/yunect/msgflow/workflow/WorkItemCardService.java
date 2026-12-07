package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.MessageAccess;
import com.yunect.msgflow.core.api.MessageWriter;
import com.yunect.msgflow.workflow.api.DiscussionLinks;
import com.yunect.msgflow.workflow.api.WorkItemAuthorization;
import com.yunect.msgflow.workflow.api.WorkItemCards;
import java.util.Objects;
import java.util.Optional;

final class WorkItemCardService implements WorkItemCards {
    private final JdbcWorkItemCardStore store;
    private final DiscussionLinks links;
    private final WorkItemAuthorization authorization;
    private final MessageWriter writer;
    private final MessageAccess messages;
    private final DetailsReader details;
    WorkItemCardService(JdbcWorkItemCardStore store, DiscussionLinks links, WorkItemAuthorization authorization,
            MessageWriter writer, MessageAccess messages, DetailsReader details) {
        this.store=Objects.requireNonNull(store); this.links=Objects.requireNonNull(links); this.authorization=Objects.requireNonNull(authorization);
        this.writer=Objects.requireNonNull(writer); this.messages=Objects.requireNonNull(messages); this.details=Objects.requireNonNull(details);
    }
    @Override public Optional<Publication> publish(ChatIdentity actor, DiscussionLinks.WorkItem item) {
        Objects.requireNonNull(actor); Objects.requireNonNull(item);
        if (!authorization.canLink(actor, item)) return Optional.empty();
        var source = links.source(actor, item);
        if (source.isEmpty()) return Optional.empty();
        var row = store.reserve(actor, item, source.get().conversationId());
        if (!row.conversationId().equals(source.get().conversationId())) throw new IllegalStateException("Card source mismatch");
        if (row.published()) return Optional.of(new Publication(row.messageId(), Status.PUBLISHED));
        if (!row.publisher().equals(actor.subjectId())) return Optional.empty();
        try {
            var receipt=writer.send(actor, row.conversationId(), row.messageId(), "发布了工作项卡片");
            if (receipt.isEmpty()) return Optional.empty();
            if (!row.messageId().equals(receipt.get().messageId())) return Optional.of(new Publication(row.messageId(), Status.PENDING));
            store.markPublished(actor, row);
            return Optional.of(new Publication(row.messageId(), Status.PUBLISHED));
        } catch (RuntimeException uncertain) {
            return Optional.of(new Publication(row.messageId(), Status.PENDING));
        }
    }
    @Override public Optional<Card> read(ChatIdentity actor, String conversationId, String messageId) {
        Objects.requireNonNull(actor);
        if (messages.readVisiblePreview(actor, conversationId, messageId).isEmpty()) return Optional.empty();
        var row = store.findMessage(actor, conversationId, messageId);
        if (row.isEmpty() || !row.get().published()) return Optional.empty();
        var result = details.read(actor, row.get().item());
        return Optional.of(result.map(d -> new Card(false, row.get().item(), d)).orElseGet(() -> new Card(true, null, null)));
    }
}
