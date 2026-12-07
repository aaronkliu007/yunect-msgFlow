package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.DiscussionLinkConflictException;
import com.yunect.msgflow.workflow.api.DiscussionLinks.Source;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;

/** MsgFlow-owned object references; callers must check both products' permissions. */
public final class JdbcExternalObjectDiscussionStore {
    public record Target(String origin, String tenant, String project, String type, UUID id) {
        public Target {
            if (id == null || !List.of("REQUIREMENT", "TASK", "DEFECT", "CASE").contains(type)) throw new IllegalArgumentException("Invalid target");
            check(origin, 255); check(tenant, 128); check(project, 128);
            var uri = java.net.URI.create(origin);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null || !(uri.getRawPath() == null || uri.getRawPath().isEmpty()) || uri.getPort() == 0 || uri.getPort() > 65535) throw new IllegalArgumentException("Invalid origin");
        }
    }
    private final DataSource dataSource;
    public JdbcExternalObjectDiscussionStore(DataSource dataSource) { this.dataSource = Objects.requireNonNull(dataSource); }

    public Optional<Source> find(ChatIdentity actor, Target target) {
        Objects.requireNonNull(actor); Objects.requireNonNull(target);
        try (var connection = dataSource.getConnection()) { return find(connection, actor, target); }
        catch (SQLException e) { throw new IllegalStateException("Discussion link unavailable", e); }
    }
    public void put(ChatIdentity actor, Target target, Source source) {
        Objects.requireNonNull(actor); Objects.requireNonNull(target); Objects.requireNonNull(source);
        check(source.conversationId(), 128);
        if (source.messageIds().isEmpty() || source.messageIds().size() > 20 || new java.util.HashSet<>(source.messageIds()).size() != source.messageIds().size()) throw new IllegalArgumentException("Invalid selection");
        source.messageIds().forEach(value -> check(value, 128));
        for (int attempt = 0; attempt < 2; attempt++) {
            try (var connection = dataSource.getConnection()) {
                connection.setAutoCommit(false);
                try {
                    var prior = find(connection, actor, target);
                    if (prior.isPresent()) {
                        if (!prior.get().equals(source)) throw new DiscussionLinkConflictException();
                        connection.commit(); return;
                    }
                    String linkId = UUID.randomUUID().toString();
                    try (var statement = connection.prepareStatement("INSERT INTO msgflow_workflow_object_link (link_id,scope_key,issuer,tenant_id,product_origin,product_tenant_id,project_id,object_type,object_id,conversation_id) VALUES (?,?,?,?,?,?,?,?,?,?)")) {
                        statement.setString(1, linkId); statement.setString(2, key(actor, target)); statement.setString(3, actor.issuer()); statement.setString(4, actor.tenantId());
                        statement.setString(5, target.origin()); statement.setString(6, target.tenant()); statement.setString(7, target.project()); statement.setString(8, target.type()); statement.setString(9, target.id().toString()); statement.setString(10, source.conversationId()); statement.executeUpdate();
                    }
                    try (var statement = connection.prepareStatement("INSERT INTO msgflow_workflow_object_link_message (link_id,ordinal,message_id) VALUES (?,?,?)")) {
                        for (int i = 0; i < source.messageIds().size(); i++) { statement.setString(1, linkId); statement.setInt(2, i); statement.setString(3, source.messageIds().get(i)); statement.addBatch(); }
                        statement.executeBatch();
                    }
                    connection.commit(); return;
                } catch (SQLException e) {
                    connection.rollback(); if (attempt == 0 && (e.getErrorCode() == 1062 || "23505".equals(e.getSQLState()))) continue;
                    throw new IllegalStateException("Discussion link unavailable", e);
                } catch (RuntimeException e) { connection.rollback(); throw e; }
            } catch (SQLException e) { throw new IllegalStateException("Discussion link unavailable", e); }
        }
        throw new IllegalStateException("Discussion link unavailable");
    }
    private Optional<Source> find(Connection connection, ChatIdentity actor, Target target) throws SQLException {
        try (var statement = connection.prepareStatement("SELECT link_id,issuer,tenant_id,product_origin,product_tenant_id,project_id,object_type,object_id,conversation_id FROM msgflow_workflow_object_link WHERE scope_key=?")) {
            statement.setString(1, key(actor, target));
            try (var rows = statement.executeQuery()) {
                if (!rows.next()) return Optional.empty();
                if (!actor.issuer().equals(rows.getString(2)) || !actor.tenantId().equals(rows.getString(3)) || !target.origin().equals(rows.getString(4)) || !target.tenant().equals(rows.getString(5)) || !target.project().equals(rows.getString(6)) || !target.type().equals(rows.getString(7)) || !target.id().toString().equals(rows.getString(8))) throw new IllegalStateException("Discussion scope mismatch");
                var ids = new ArrayList<String>();
                try (var child = connection.prepareStatement("SELECT message_id FROM msgflow_workflow_object_link_message WHERE link_id=? ORDER BY ordinal")) {
                    child.setString(1, rows.getString(1)); try (var result = child.executeQuery()) { while (result.next()) ids.add(result.getString(1)); }
                }
                if (ids.isEmpty() || ids.size() > 20) throw new IllegalStateException("Invalid discussion link");
                return Optional.of(new Source(rows.getString(9), ids));
            }
        }
    }
    private static String key(ChatIdentity actor, Target target) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            for (String value : List.of("msgflow-external-object-v1", actor.issuer(), actor.tenantId(), target.origin(), target.tenant(), target.project(), target.type(), target.id().toString())) {
                byte[] bytes = value.getBytes(StandardCharsets.UTF_8); digest.update(ByteBuffer.allocate(4).putInt(bytes.length).array()); digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private static void check(String value, int max) { if (value == null || value.isBlank() || value.length() > max || value.chars().anyMatch(Character::isISOControl)) throw new IllegalArgumentException("Invalid identifier"); }
}
