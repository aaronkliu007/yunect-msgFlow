package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.DirectoryAdministration;
import com.yunect.msgflow.core.api.DirectoryRoleManagement;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.function.Predicate;
import javax.sql.DataSource;

/** 目录管理角色为 msgFlow 私有角色，首次管理员由受信部署配置确定。 */
public final class JdbcDirectoryAdministrators implements DirectoryAdministration,DirectoryRoleManagement {
    private final DataSource dataSource;
    private final Predicate<ChatIdentity> currentIdentity;
    private final Predicate<ChatIdentity> bootstrap;
    public JdbcDirectoryAdministrators(DataSource dataSource,Predicate<ChatIdentity> currentIdentity,Predicate<ChatIdentity> bootstrap) {
        this.dataSource=Objects.requireNonNull(dataSource);this.currentIdentity=Objects.requireNonNull(currentIdentity);this.bootstrap=Objects.requireNonNull(bootstrap);
    }
    @Override public boolean canManage(ChatIdentity actor) {
        Objects.requireNonNull(actor);if(!currentIdentity.test(actor))return false;
        if(bootstrap.test(actor))try(var c=dataSource.getConnection()){return bootstrapAllowed(c,actor,false);}catch(SQLException failure){throw new IllegalStateException("Directory authorization unavailable",failure);}
        try(var c=dataSource.getConnection();var s=c.prepareStatement("SELECT r.enabled FROM msgflow_core_directory_admin r JOIN msgflow_core_employee e ON e.issuer=r.issuer AND e.tenant_id=r.tenant_id AND e.subject_id=r.subject_id WHERE r.issuer=? AND r.tenant_id=? AND r.subject_id=? AND e.enabled=TRUE")) {
            s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,actor.subjectId());try(var rows=s.executeQuery()){return rows.next()&&rows.getBoolean(1);}
        } catch(SQLException failure){throw new IllegalStateException("Directory authorization unavailable",failure);}
    }
    void requireLocked(Connection c,ChatIdentity actor)throws SQLException {
        if(!currentIdentity.test(actor))throw new SecurityException("Directory management denied");
        if(bootstrap.test(actor)){if(!bootstrapAllowed(c,actor,true))throw new SecurityException("Directory management denied");return;}
        if(!EmployeeDirectoryLock.active(c,actor,actor.subjectId()))throw new SecurityException("Directory management denied");
        try(var s=c.prepareStatement("SELECT enabled FROM msgflow_core_directory_admin WHERE issuer=? AND tenant_id=? AND subject_id=? FOR UPDATE")) {
            s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,actor.subjectId());
            try(var rows=s.executeQuery()){if(!rows.next()||!rows.getBoolean(1))throw new SecurityException("Directory management denied");}
        }
    }
    private boolean bootstrapAllowed(Connection c,ChatIdentity actor,boolean lock)throws SQLException {
        try(var s=c.prepareStatement("SELECT enabled FROM msgflow_core_employee WHERE issuer=? AND tenant_id=? AND subject_id=?"+(lock?" FOR UPDATE":""))) {
            s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,actor.subjectId());
            try(var rows=s.executeQuery()){return !rows.next()||rows.getBoolean(1);}
        }
    }
    @Override public void set(ChatIdentity actor,String targetSubjectId,boolean enabled) {
        Objects.requireNonNull(actor);
        validate(targetSubjectId);
        try(var c=dataSource.getConnection()) {
            c.setAutoCommit(false);
            try {
                requireLocked(c,actor);
                if(!enabled&&bootstrap.test(new ChatIdentity(actor.issuer(),actor.tenantId(),targetSubjectId)))throw new IllegalArgumentException("Bootstrap administrator is managed by deployment configuration");
                if(!EmployeeDirectoryLock.active(c,actor,targetSubjectId))throw new IllegalArgumentException("Employee unavailable");
                boolean exists;
                try(var query=c.prepareStatement("SELECT enabled FROM msgflow_core_directory_admin WHERE issuer=? AND tenant_id=? AND subject_id=? FOR UPDATE")) {
                    query.setString(1,actor.issuer());query.setString(2,actor.tenantId());query.setString(3,targetSubjectId);try(var rows=query.executeQuery()){exists=rows.next();}
                }
                if(exists)try(var update=c.prepareStatement("UPDATE msgflow_core_directory_admin SET enabled=? WHERE issuer=? AND tenant_id=? AND subject_id=?")) {
                    update.setBoolean(1,enabled);update.setString(2,actor.issuer());update.setString(3,actor.tenantId());update.setString(4,targetSubjectId);update.executeUpdate();
                }
                else try(var insert=c.prepareStatement("INSERT INTO msgflow_core_directory_admin (issuer,tenant_id,subject_id,enabled) VALUES (?,?,?,?)")) {
                    insert.setString(1,actor.issuer());insert.setString(2,actor.tenantId());insert.setString(3,targetSubjectId);insert.setBoolean(4,enabled);insert.executeUpdate();
                }
                DirectoryAudit.append(c,actor,targetSubjectId,enabled?"DIRECTORY_ADMIN_GRANTED":"DIRECTORY_ADMIN_REVOKED");
                c.commit();
            } catch(SQLException|RuntimeException failure){c.rollback();throw failure;}
        } catch(SQLException failure){throw new IllegalStateException("Directory role update unavailable",failure);}
    }
    @Override public RoleStatus status(ChatIdentity actor,String targetSubjectId) {
        Objects.requireNonNull(actor);validate(targetSubjectId);
        try(var c=dataSource.getConnection()) {
            c.setAutoCommit(false);
            try {
                requireLocked(c,actor);
                boolean assigned;
                try(var s=c.prepareStatement("SELECT enabled FROM msgflow_core_directory_admin WHERE issuer=? AND tenant_id=? AND subject_id=?")) {
                    s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,targetSubjectId);try(var rows=s.executeQuery()){assigned=rows.next()&&rows.getBoolean(1);}
                }
                boolean configured=bootstrap.test(new ChatIdentity(actor.issuer(),actor.tenantId(),targetSubjectId));
                c.commit();return new RoleStatus(assigned,configured);
            } catch(SQLException|RuntimeException failure){c.rollback();throw failure;}
        } catch(SQLException failure){throw new IllegalStateException("Directory role lookup unavailable",failure);}
    }
    private static void validate(String subject){if(subject==null||subject.isBlank()||subject.length()>255||subject.chars().anyMatch(Character::isISOControl))throw new IllegalArgumentException("Invalid target identity");}
}
