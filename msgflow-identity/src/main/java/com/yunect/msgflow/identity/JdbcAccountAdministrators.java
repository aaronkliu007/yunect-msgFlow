package com.yunect.msgflow.identity;

import com.yunect.msgflow.identity.api.AccountManagement;
import com.yunect.msgflow.identity.api.AccountManagementAuthorization;
import com.yunect.msgflow.identity.api.AccountAdministratorManagement;
import com.yunect.msgflow.identity.api.LastAccountAdministratorException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import javax.sql.DataSource;

/** 身份模块专属账号管理员授权，目录管理员不自动获得此权限。 */
public final class JdbcAccountAdministrators implements AccountManagementAuthorization, AccountAdministratorManagement {
    private final DataSource dataSource;
    public JdbcAccountAdministrators(DataSource dataSource) { this.dataSource=Objects.requireNonNull(dataSource); }
    boolean uses(DataSource source) { return dataSource == source; }
    @Override public boolean canManage(AccountManagement.Actor actor) {
        if (actor == null) return false;
        try (var connection=dataSource.getConnection()) { return allowed(connection,actor,false); }
        catch(SQLException failure) { throw new IllegalStateException("Account authorization unavailable", failure); }
    }
    void requireLocked(Connection connection, AccountManagement.Actor actor) throws SQLException {
        if (actor == null || !allowed(connection,actor,true)) throw new SecurityException("Account management denied");
    }
    @Override public void set(AccountManagement.Actor actor, String targetSubjectId, boolean enabled) {
        if(actor==null||targetSubjectId==null||targetSubjectId.isBlank()||targetSubjectId.length()>255||targetSubjectId.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid account administrator");
        try(var connection=dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                lockChanges(connection);requireLocked(connection,actor);
                boolean active;
                try(var query=connection.prepareStatement("SELECT enabled FROM msgflow_identity_account WHERE tenant_id=? AND subject_id=? FOR UPDATE")) {
                    query.setString(1,actor.tenantId());query.setString(2,targetSubjectId);
                    try(var rows=query.executeQuery()){if(!rows.next())throw new IllegalArgumentException("Account unavailable");active=rows.getBoolean(1);}
                }
                if(enabled&&!active)throw new IllegalArgumentException("Account unavailable");
                Boolean assigned=assigned(connection,actor.issuer(),actor.tenantId(),targetSubjectId);
                if(assigned!=null&&assigned==enabled){connection.commit();return;}
                if(!enabled&&Boolean.TRUE.equals(assigned)&&active)requireAnotherAdministrator(connection,actor.issuer(),actor.tenantId());
                if(assigned==null) {
                    if(!enabled){connection.commit();return;}
                    try(var insert=connection.prepareStatement("INSERT INTO msgflow_identity_account_administrator (issuer,tenant_id,subject_id,enabled) VALUES (?,?,?,?)")) {
                        insert.setString(1,actor.issuer());insert.setString(2,actor.tenantId());insert.setString(3,targetSubjectId);insert.setBoolean(4,true);insert.executeUpdate();
                    }
                } else try(var update=connection.prepareStatement("UPDATE msgflow_identity_account_administrator SET enabled=? WHERE issuer=? AND tenant_id=? AND subject_id=?")) {
                    update.setBoolean(1,enabled);update.setString(2,actor.issuer());update.setString(3,actor.tenantId());update.setString(4,targetSubjectId);update.executeUpdate();
                }
                JdbcCredentialRepository.audit(connection,actor.tenantId(),targetSubjectId,actor.subjectId(),enabled?"ADMIN_GRANTED":"ADMIN_REVOKED");
                connection.commit();
            } catch(SQLException|RuntimeException failure) {
                try{connection.rollback();}catch(SQLException rollbackFailure){failure.addSuppressed(rollbackFailure);}throw failure;
            }
        } catch(SQLException failure){throw new IllegalStateException("Account authorization unavailable",failure);}
    }
    static void lockChanges(Connection connection) throws SQLException {
        try(var lock=connection.prepareStatement("SELECT sealed FROM msgflow_identity_bootstrap WHERE lock_id=1 FOR UPDATE");var rows=lock.executeQuery()) {
            if(!rows.next())throw new IllegalStateException("Account management lock unavailable");
        }
    }
    static void protectLast(Connection connection,String tenantId,String subjectId) throws SQLException {
        var issuers=new java.util.ArrayList<String>();
        try(var query=connection.prepareStatement("SELECT issuer FROM msgflow_identity_account_administrator WHERE tenant_id=? AND subject_id=? AND enabled=TRUE FOR UPDATE")) {
            query.setString(1,tenantId);query.setString(2,subjectId);
            try(var rows=query.executeQuery()){while(rows.next())issuers.add(rows.getString(1));}
        }
        for(String issuer:issuers)requireAnotherAdministrator(connection,issuer,tenantId);
    }
    private static Boolean assigned(Connection connection,String issuer,String tenantId,String subjectId) throws SQLException {
        try(var query=connection.prepareStatement("SELECT enabled FROM msgflow_identity_account_administrator WHERE issuer=? AND tenant_id=? AND subject_id=? FOR UPDATE")) {
            query.setString(1,issuer);query.setString(2,tenantId);query.setString(3,subjectId);
            try(var rows=query.executeQuery()){return rows.next()?rows.getBoolean(1):null;}
        }
    }
    private static void requireAnotherAdministrator(Connection connection,String issuer,String tenantId) throws SQLException {
        try(var query=connection.prepareStatement("SELECT COUNT(*) FROM msgflow_identity_account_administrator r JOIN msgflow_identity_account a ON a.tenant_id=r.tenant_id AND a.subject_id=r.subject_id WHERE r.issuer=? AND r.tenant_id=? AND r.enabled=TRUE AND a.enabled=TRUE")) {
            query.setString(1,issuer);query.setString(2,tenantId);
            try(var rows=query.executeQuery()){if(!rows.next()||rows.getLong(1)<=1)throw new LastAccountAdministratorException();}
        }
    }
    private boolean allowed(Connection connection, AccountManagement.Actor actor, boolean lock) throws SQLException {
        try (var query=connection.prepareStatement("SELECT r.enabled,a.enabled FROM msgflow_identity_account_administrator r JOIN msgflow_identity_account a ON a.tenant_id=r.tenant_id AND a.subject_id=r.subject_id WHERE r.issuer=? AND r.tenant_id=? AND r.subject_id=?"+(lock?" FOR UPDATE":""))) {
            query.setString(1,actor.issuer());query.setString(2,actor.tenantId());query.setString(3,actor.subjectId());
            try (var rows=query.executeQuery()) { return rows.next() && rows.getBoolean(1) && rows.getBoolean(2); }
        }
    }
}
