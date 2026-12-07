package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.DiscussionLinks.WorkItem;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;

/** 仅保存本模块的卡片索引和发布状态，不保存业务内容。 */
final class JdbcWorkItemCardStore {
    record Row(WorkItem item, String conversationId, String messageId, String publisher, boolean published) { }
    private final DataSource dataSource;
    JdbcWorkItemCardStore(DataSource dataSource) { this.dataSource = Objects.requireNonNull(dataSource); }

    Row reserve(ChatIdentity actor, WorkItem item, String conversationId) {
        var previous = findItem(actor, item);
        if (previous.isPresent()) return previous.get();
        try (var c = dataSource.getConnection(); var s = c.prepareStatement(
                "INSERT INTO msgflow_workflow_card VALUES (?,?,?,?,?,?,?,?)")) {
            s.setString(1, actor.issuer()); s.setString(2, actor.tenantId()); s.setString(3, item.projectId());
            s.setString(4, item.workItemId().toString()); s.setString(5, conversationId);
            s.setString(6, UUID.randomUUID().toString()); s.setString(7, actor.subjectId()); s.setBoolean(8, false);
            s.executeUpdate();
        } catch (SQLException failure) {
            if (failure.getErrorCode() != 1062 && !"23505".equals(failure.getSQLState()))
                throw new IllegalStateException("Unable to reserve card", failure);
        }
        return findItem(actor, item).orElseThrow(() -> new IllegalStateException("Unable to reserve card"));
    }
    Optional<Row> findItem(ChatIdentity actor, WorkItem item) {
        return find(actor, "project_id=? AND work_item_id=?", item.projectId(), item.workItemId().toString());
    }
    Optional<Row> findMessage(ChatIdentity actor, String conversationId, String messageId) {
        return find(actor, "conversation_id=? AND message_id=?", conversationId, messageId);
    }
    private Optional<Row> find(ChatIdentity actor, String predicate, String first, String second) {
        try (var c = dataSource.getConnection(); var s = c.prepareStatement(
                "SELECT project_id,work_item_id,conversation_id,message_id,publisher_subject,published FROM msgflow_workflow_card WHERE issuer=? AND tenant_id=? AND " + predicate)) {
            s.setString(1, actor.issuer()); s.setString(2, actor.tenantId()); s.setString(3, first); s.setString(4, second);
            try (var r = s.executeQuery()) {
                return r.next() ? Optional.of(new Row(new WorkItem(r.getString(1), UUID.fromString(r.getString(2))),
                        r.getString(3), r.getString(4), r.getString(5), r.getBoolean(6))) : Optional.empty();
            }
        } catch (SQLException failure) { throw new IllegalStateException("Unable to read card", failure); }
    }
    void markPublished(ChatIdentity actor, Row row) {
        try (var c = dataSource.getConnection(); var s = c.prepareStatement(
                "UPDATE msgflow_workflow_card SET published=TRUE WHERE issuer=? AND tenant_id=? AND project_id=? AND work_item_id=? AND message_id=? AND publisher_subject=?")) {
            s.setString(1, actor.issuer()); s.setString(2, actor.tenantId()); s.setString(3, row.item().projectId());
            s.setString(4, row.item().workItemId().toString()); s.setString(5, row.messageId()); s.setString(6, actor.subjectId());
            if (s.executeUpdate() != 1) throw new IllegalStateException("Unable to mark card published");
        } catch (SQLException failure) { throw new IllegalStateException("Unable to mark card published", failure); }
    }
}
