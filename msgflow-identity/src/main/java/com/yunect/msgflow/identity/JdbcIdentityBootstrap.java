package com.yunect.msgflow.identity;

import com.yunect.msgflow.identity.api.AccountManagement;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import javax.sql.DataSource;
import org.yunect.foundation.security.PasswordHasher;

/** 仅供经确认的离线引导入口调用；不注册网络接口。调用者负责清理密码数组。 */
public final class JdbcIdentityBootstrap {
    private final DataSource dataSource;
    private final PasswordHasher passwords;
    public JdbcIdentityBootstrap(DataSource dataSource, PasswordHasher passwords) {
        this.dataSource=Objects.requireNonNull(dataSource);this.passwords=Objects.requireNonNull(passwords);
    }
    public void create(AccountManagement.Actor administrator, String loginName, char[] password) {
        Objects.requireNonNull(administrator);
        if(loginName==null||loginName.isBlank()||loginName.length()>255||loginName.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid login name");
        String hash=passwords.hash(password);
        try(var connection=dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                try(var lock=connection.prepareStatement("SELECT sealed FROM msgflow_identity_bootstrap WHERE lock_id=1 FOR UPDATE");var rows=lock.executeQuery()) {
                    if(!rows.next()||rows.getBoolean(1)||rows.next())throw new IllegalStateException("Bootstrap unavailable");
                }
                if(!empty(connection,"msgflow_identity_account")||!empty(connection,"msgflow_identity_account_administrator")||!empty(connection,"msgflow_identity_account_audit"))
                    throw new IllegalStateException("Bootstrap unavailable");
                try(var insert=connection.prepareStatement("INSERT INTO msgflow_identity_account (tenant_id,login_name,subject_id,password_hash,enabled,record_version) VALUES (?,?,?,?,TRUE,0)")) {
                    insert.setString(1,administrator.tenantId());insert.setString(2,loginName);insert.setString(3,administrator.subjectId());insert.setString(4,hash);
                    if(insert.executeUpdate()!=1)throw new IllegalStateException("Bootstrap unavailable");
                }
                try(var insert=connection.prepareStatement("INSERT INTO msgflow_identity_account_administrator (issuer,tenant_id,subject_id,enabled) VALUES (?,?,?,TRUE)")) {
                    insert.setString(1,administrator.issuer());insert.setString(2,administrator.tenantId());insert.setString(3,administrator.subjectId());
                    if(insert.executeUpdate()!=1)throw new IllegalStateException("Bootstrap unavailable");
                }
                try(var audit=connection.prepareStatement("INSERT INTO msgflow_identity_account_audit (tenant_id,subject_id,actor_subject,action,occurred_at) VALUES (?,?,?,'BOOTSTRAP',CURRENT_TIMESTAMP)")) {
                    audit.setString(1,administrator.tenantId());audit.setString(2,administrator.subjectId());audit.setString(3,administrator.subjectId());
                    if(audit.executeUpdate()!=1)throw new IllegalStateException("Bootstrap unavailable");
                }
                try(var seal=connection.prepareStatement("UPDATE msgflow_identity_bootstrap SET sealed=TRUE WHERE lock_id=1 AND sealed=FALSE")) {
                    if(seal.executeUpdate()!=1)throw new IllegalStateException("Bootstrap unavailable");
                }
                connection.commit();
            } catch(SQLException|RuntimeException failure) {
                try{connection.rollback();}catch(SQLException rollbackFailure){failure.addSuppressed(rollbackFailure);}
                throw failure;
            }
        } catch(SQLException failure){throw new IllegalStateException("Bootstrap unavailable",failure);}
    }
    private static boolean empty(Connection connection,String table) throws SQLException {
        try(var query=connection.prepareStatement("SELECT COUNT(*) FROM "+table);var rows=query.executeQuery()) {
            return rows.next()&&rows.getLong(1)==0;
        }
    }
}
