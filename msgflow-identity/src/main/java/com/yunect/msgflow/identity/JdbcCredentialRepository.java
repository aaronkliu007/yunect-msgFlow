package com.yunect.msgflow.identity;

import com.yunect.msgflow.identity.api.AccountConflictException;
import com.yunect.msgflow.identity.api.AccountManagement;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;

/** 身份模块专属数据源；不会读取其他模块的数据表。 */
public final class JdbcCredentialRepository implements CredentialRepository {
    private final DataSource dataSource;

    public JdbcCredentialRepository(DataSource dataSource) { this.dataSource = Objects.requireNonNull(dataSource); }
    boolean sharesDataSource(JdbcAccountAdministrators authorization) { return authorization.uses(dataSource); }

    @Override public Optional<Credential> find(String tenantId, String loginName) {
        requireText(tenantId, 128); requireText(loginName, 255);
        try (var connection = dataSource.getConnection(); var query = connection.prepareStatement(
                "SELECT tenant_id,login_name,subject_id,password_hash,enabled,record_version FROM msgflow_identity_account WHERE tenant_id=? AND login_name=?")) {
            query.setString(1, tenantId); query.setString(2, loginName);
            try (var rows = query.executeQuery()) {
                if (!rows.next()) return Optional.empty();
                var account = new Credential(rows.getString(1), rows.getString(2), rows.getString(3), rows.getString(4), rows.getBoolean(5), rows.getLong(6));
                if (rows.next()) throw new IllegalStateException("Duplicate account records");
                return Optional.of(account);
            }
        } catch (SQLException failure) { throw new IllegalStateException("Account storage unavailable", failure); }
    }

    java.util.Optional<com.yunect.msgflow.identity.api.AccountDirectory.Account> findBySubjectAuthorized(AccountManagement.Actor actor,String subjectId,JdbcAccountAdministrators authorization) {
        try(var connection=dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                authorization.requireLocked(connection,actor);
                try(var query=connection.prepareStatement("SELECT login_name,subject_id,enabled,record_version FROM msgflow_identity_account WHERE tenant_id=? AND subject_id=?")) {
                    query.setString(1,actor.tenantId());query.setString(2,subjectId);
                    try(var rows=query.executeQuery()) {
                        var value=rows.next()?java.util.Optional.of(new com.yunect.msgflow.identity.api.AccountDirectory.Account(rows.getString(1),rows.getString(2),rows.getBoolean(3),rows.getLong(4))):java.util.Optional.<com.yunect.msgflow.identity.api.AccountDirectory.Account>empty();
                        connection.commit();return value;
                    }
                }
            } catch(SQLException|RuntimeException failure){connection.rollback();throw failure;}
        } catch(SQLException failure){throw new IllegalStateException("Account lookup unavailable",failure);}
    }

    /** 仅供身份模块内部账户管理使用；调用方负责鉴权及密码哈希。 */
    void create(Credential account, String actorSubject) {
        create(account, actorSubject, null, null);
    }
    void createAuthorized(Credential account, AccountManagement.Actor actor, JdbcAccountAdministrators authorization) {
        create(account, actor.subjectId(), actor, authorization);
    }
    private void create(Credential account, String actorSubject, AccountManagement.Actor actor, JdbcAccountAdministrators authorization) {
        Objects.requireNonNull(account);
        requireText(account.tenantId(), 128); requireText(account.loginName(), 255);
        requireText(account.subjectId(), 255); requireText(account.passwordHash(), 512);
        requireText(actorSubject, 255);
        if (account.version() != 0) throw new IllegalArgumentException("Invalid initial account version");
        transaction(connection -> {
            if (authorization != null) authorization.requireLocked(connection, actor);
            try (var statement = connection.prepareStatement("INSERT INTO msgflow_identity_account (tenant_id,login_name,subject_id,password_hash,enabled,record_version) VALUES (?,?,?,?,?,0)")) {
                statement.setString(1, account.tenantId()); statement.setString(2, account.loginName());
                statement.setString(3, account.subjectId()); statement.setString(4, account.passwordHash()); statement.setBoolean(5, account.enabled());
                if (statement.executeUpdate() != 1) throw new IllegalStateException("Account creation failed");
            } catch (SQLException failure) {
                if (failure.getErrorCode()==1062 || "23505".equals(failure.getSQLState())) throw new AccountConflictException();
                throw failure;
            }
            audit(connection, account.tenantId(), account.subjectId(), actorSubject, "CREATED");
        });
    }

    void changePassword(String tenantId, String loginName, long expectedVersion, String passwordHash, String actorSubject) {
        requireText(passwordHash, 512);
        update(tenantId, loginName, expectedVersion, actorSubject, "PASSWORD_CHANGED", "password_hash", passwordHash, null, null);
    }

    void setEnabled(String tenantId, String loginName, long expectedVersion, boolean enabled, String actorSubject) {
        update(tenantId, loginName, expectedVersion, actorSubject, enabled ? "ENABLED" : "DISABLED", "enabled", enabled, null, null);
    }

    void changePasswordAuthorized(AccountManagement.Actor actor, String loginName, long expectedVersion, String passwordHash, JdbcAccountAdministrators authorization) {
        requireText(passwordHash, 512);
        update(actor.tenantId(), loginName, expectedVersion, actor.subjectId(), "PASSWORD_CHANGED", "password_hash", passwordHash, actor, authorization);
    }
    void setEnabledAuthorized(AccountManagement.Actor actor, String loginName, long expectedVersion, boolean enabled, JdbcAccountAdministrators authorization) {
        update(actor.tenantId(), loginName, expectedVersion, actor.subjectId(), enabled ? "ENABLED" : "DISABLED", "enabled", enabled, actor, authorization);
    }

    private void update(String tenantId, String loginName, long version, String actor, String action, String column, Object value, AccountManagement.Actor principal, JdbcAccountAdministrators authorization) {
        requireText(tenantId, 128); requireText(loginName, 255); requireText(actor, 255);
        if (version < 0 || version == Long.MAX_VALUE) throw new IllegalArgumentException("Invalid account version");
        transaction(connection -> {
            if (authorization != null && "enabled".equals(column)) JdbcAccountAdministrators.lockChanges(connection);
            if (authorization != null) authorization.requireLocked(connection, principal);
            if (authorization != null && "enabled".equals(column) && Boolean.FALSE.equals(value)) {
                try(var query=connection.prepareStatement("SELECT subject_id,enabled FROM msgflow_identity_account WHERE tenant_id=? AND login_name=? FOR UPDATE")) {
                    query.setString(1,tenantId);query.setString(2,loginName);
                    try(var rows=query.executeQuery()) {if(rows.next()&&rows.getBoolean(2))JdbcAccountAdministrators.protectLast(connection,tenantId,rows.getString(1));}
                }
            }
            try (var statement = connection.prepareStatement("UPDATE msgflow_identity_account SET " + column + "=?,record_version=record_version+1 WHERE tenant_id=? AND login_name=? AND record_version=?")) {
                statement.setObject(1, value); statement.setString(2, tenantId); statement.setString(3, loginName); statement.setLong(4, version);
                if (statement.executeUpdate() != 1) throw new AccountConflictException();
            }
            try (var query = connection.prepareStatement("SELECT subject_id FROM msgflow_identity_account WHERE tenant_id=? AND login_name=?")) {
                query.setString(1, tenantId); query.setString(2, loginName);
                try (var rows = query.executeQuery()) {
                    if (!rows.next()) throw new IllegalStateException("Account unavailable");
                    audit(connection, tenantId, rows.getString(1), actor, action);
                }
            }
        });
    }

    static void audit(Connection connection, String tenantId, String subjectId, String actor, String action) throws SQLException {
        try (var statement = connection.prepareStatement("INSERT INTO msgflow_identity_account_audit (tenant_id,subject_id,actor_subject,action,occurred_at) VALUES (?,?,?,?,CURRENT_TIMESTAMP)")) {
            statement.setString(1, tenantId); statement.setString(2, subjectId); statement.setString(3, actor); statement.setString(4, action);
            if (statement.executeUpdate() != 1) throw new IllegalStateException("Account audit failed");
        }
    }

    private void transaction(Transaction operation) {
        try (var connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try { operation.run(connection); connection.commit(); }
            catch (SQLException | RuntimeException failure) {
                try { connection.rollback(); } catch (SQLException rollbackFailure) { failure.addSuppressed(rollbackFailure); }
                throw failure;
            }
        } catch (SQLException failure) { throw new IllegalStateException("Account storage unavailable", failure); }
    }

    @FunctionalInterface private interface Transaction { void run(Connection connection) throws SQLException; }

    private static void requireText(String value, int maximum) {
        if (value == null || value.isBlank() || value.length() > maximum) throw new IllegalArgumentException("Invalid account field");
    }
}
