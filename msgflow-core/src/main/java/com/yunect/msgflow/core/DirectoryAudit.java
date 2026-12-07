package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

/** 管理变更与审计记录在同一事务内提交。 */
final class DirectoryAudit {
    private DirectoryAudit() {}
    static void append(Connection connection, ChatIdentity actor, String target, String action) throws SQLException {
        try (var statement = connection.prepareStatement("INSERT INTO msgflow_core_directory_audit (event_id,issuer,tenant_id,actor_subject,target_subject,action,occurred_at) VALUES (?,?,?,?,?,?,?)")) {
            statement.setString(1, UUID.randomUUID().toString());
            statement.setString(2, actor.issuer());
            statement.setString(3, actor.tenantId());
            statement.setString(4, actor.subjectId());
            statement.setString(5, target);
            statement.setString(6, action);
            statement.setTimestamp(7, Timestamp.from(Instant.now()));
            statement.executeUpdate();
        }
    }
}
