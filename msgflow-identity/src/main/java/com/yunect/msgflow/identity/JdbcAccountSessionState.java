package com.yunect.msgflow.identity;

import com.yunect.msgflow.identity.api.AccountSessionState;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;

/** 只读取本模块账号状态，不读取密码哈希；存储故障不伪装成账号不存在。 */
public final class JdbcAccountSessionState implements AccountSessionState {
    private final DataSource source;
    public JdbcAccountSessionState(DataSource source) { this.source = Objects.requireNonNull(source); }
    @Override public Optional<State> find(String tenantId, String subjectId) {
        validate(tenantId, 128); validate(subjectId, 255);
        try (var connection=source.getConnection(); var query=connection.prepareStatement(
                "SELECT tenant_id,subject_id,enabled,record_version FROM msgflow_identity_account WHERE tenant_id=? AND subject_id=?")) {
            query.setString(1, tenantId); query.setString(2, subjectId);
            try (var rows=query.executeQuery()) {
                if (!rows.next()) return Optional.empty();
                if (!tenantId.equals(rows.getString(1)) || !subjectId.equals(rows.getString(2))) throw new IllegalStateException("Invalid account record");
                boolean enabled=rows.getBoolean(3); if (rows.wasNull()) throw new IllegalStateException("Invalid account record");
                long version=rows.getLong(4); if (rows.wasNull() || version<0 || rows.next()) throw new IllegalStateException("Invalid account record");
                return Optional.of(new State(enabled,version));
            }
        } catch (SQLException failure) { throw new IllegalStateException("Account storage unavailable",failure); }
    }
    private static void validate(String value, int limit) {
        if (value==null || value.isBlank() || value.length()>limit || value.chars().anyMatch(Character::isISOControl)) throw new IllegalArgumentException("Invalid account identity");
    }
}
