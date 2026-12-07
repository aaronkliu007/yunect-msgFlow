package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.ContactDirectory;
import com.yunect.msgflow.core.api.DirectoryAdministration;
import com.yunect.msgflow.core.api.DirectoryConflictException;
import com.yunect.msgflow.core.api.EmployeeDirectory;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.sql.DataSource;

/** 仅维护 msgFlow 自有人员资料，不查询其他系统私有表。 */
public final class JdbcEmployeeDirectory implements EmployeeDirectory {
    private final DataSource dataSource;
    private final DirectoryAdministration authorization;
    public JdbcEmployeeDirectory(DataSource dataSource,DirectoryAdministration authorization){this.dataSource=Objects.requireNonNull(dataSource);this.authorization=Objects.requireNonNull(authorization);}
    @Override public Employee save(ChatIdentity actor,Employee input) {
        Objects.requireNonNull(actor);Objects.requireNonNull(input);
        if(!authorization.canManage(actor))throw new SecurityException("Directory management denied");
        validate(input.subjectId(),255,false);validate(input.displayName(),255,false);validate(input.organization(),255,true);
        if(input.version()<0||input.version()==Long.MAX_VALUE)throw new IllegalArgumentException("Invalid directory version");
        try(var c=dataSource.getConnection()) {
          c.setAutoCommit(false);
          try {
            if(authorization instanceof JdbcDirectoryAdministrators roles)roles.requireLocked(c,actor);
            else if(!authorization.canManage(actor))throw new SecurityException("Directory management denied");
            if(input.version()==0) {
                try(var s=c.prepareStatement("INSERT INTO msgflow_core_employee (issuer,tenant_id,subject_id,display_name,organization,enabled,record_version) VALUES (?,?,?,?,?,?,1)")) {
                    s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,input.subjectId());s.setString(4,input.displayName());s.setString(5,input.organization());s.setBoolean(6,input.enabled());s.executeUpdate();
                } catch(SQLException duplicate){if(duplicate.getErrorCode()==1062||"23505".equals(duplicate.getSQLState()))throw new DirectoryConflictException();throw duplicate;}
            } else try(var s=c.prepareStatement("UPDATE msgflow_core_employee SET display_name=?,organization=?,enabled=?,record_version=record_version+1 WHERE issuer=? AND tenant_id=? AND subject_id=? AND record_version=?")) {
                s.setString(1,input.displayName());s.setString(2,input.organization());s.setBoolean(3,input.enabled());s.setString(4,actor.issuer());s.setString(5,actor.tenantId());s.setString(6,input.subjectId());s.setLong(7,input.version());
                if(s.executeUpdate()!=1)throw new DirectoryConflictException();
            }
            DirectoryAudit.append(c,actor,input.subjectId(),input.enabled()?"EMPLOYEE_SAVED_ENABLED":"EMPLOYEE_SAVED_DISABLED");
            c.commit();return new Employee(input.subjectId(),input.displayName(),input.organization(),input.enabled(),input.version()+1);
          } catch(SQLException|RuntimeException failure){c.rollback();throw failure;}
        } catch(SQLException failure){throw new IllegalStateException("Directory update unavailable",failure);}
    }
    @Override public boolean active(ChatIdentity actor) {
        Objects.requireNonNull(actor);
        try(var c=dataSource.getConnection()){return active(c,actor);}catch(SQLException failure){throw new IllegalStateException("Directory unavailable",failure);}
    }
    private boolean active(Connection c,ChatIdentity actor)throws SQLException {
        try(var s=c.prepareStatement("SELECT enabled FROM msgflow_core_employee WHERE issuer=? AND tenant_id=? AND subject_id=?")) {
            s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,actor.subjectId());
            try(var rows=s.executeQuery()){return rows.next()&&rows.getBoolean(1);}
        }
    }
    @Override public EmployeePage list(ChatIdentity actor,String keyword,String after) {
        Objects.requireNonNull(actor);validate(keyword,128,true);if(after!=null)validate(after,255,false);
        if(!authorization.canManage(actor))throw new SecurityException("Directory management denied");
        String pattern="%"+keyword.replace("!","!!").replace("%","!%").replace("_","!_")+"%";
        String sql="SELECT subject_id,display_name,organization,enabled,record_version FROM msgflow_core_employee WHERE issuer=? AND tenant_id=? "
            +"AND (LOWER(display_name) LIKE LOWER(?) ESCAPE '!' OR LOWER(organization) LIKE LOWER(?) ESCAPE '!' OR LOWER(subject_id) LIKE LOWER(?) ESCAPE '!') "
            +(after==null?"":"AND subject_id>? ")+"ORDER BY subject_id LIMIT 21";
        try(var c=dataSource.getConnection()) {
            c.setAutoCommit(false);
            try {
                if(authorization instanceof JdbcDirectoryAdministrators roles)roles.requireLocked(c,actor);
                else if(!authorization.canManage(actor))throw new SecurityException("Directory management denied");
                try(var s=c.prepareStatement(sql)) {
                    int i=1;s.setString(i++,actor.issuer());s.setString(i++,actor.tenantId());s.setString(i++,pattern);s.setString(i++,pattern);s.setString(i++,pattern);if(after!=null)s.setString(i,after);
                    var items=new ArrayList<Employee>();try(var rows=s.executeQuery()){while(rows.next())items.add(new Employee(rows.getString(1),rows.getString(2),rows.getString(3),rows.getBoolean(4),rows.getLong(5)));}
                    boolean more=items.size()>20;var page=more?items.subList(0,20):items;c.commit();
                    return new EmployeePage(List.copyOf(page),more?page.getLast().subjectId():null);
                }
            } catch(SQLException|RuntimeException failure){c.rollback();throw failure;}
        } catch(SQLException failure){throw new IllegalStateException("Directory unavailable",failure);}
    }
    @Override public java.util.Optional<Employee> find(ChatIdentity actor,String subject) {
        Objects.requireNonNull(actor);validate(subject,255,false);
        if(!authorization.canManage(actor))throw new SecurityException("Directory management denied");
        try(var c=dataSource.getConnection()) {
            c.setAutoCommit(false);
            try {
                if(authorization instanceof JdbcDirectoryAdministrators roles)roles.requireLocked(c,actor);
                else if(!authorization.canManage(actor))throw new SecurityException("Directory management denied");
                try(var s=c.prepareStatement("SELECT display_name,organization,enabled,record_version FROM msgflow_core_employee WHERE issuer=? AND tenant_id=? AND subject_id=?")) {
                    s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,subject);
                    try(var rows=s.executeQuery()) {
                        var result=rows.next()?java.util.Optional.of(new Employee(subject,rows.getString(1),rows.getString(2),rows.getBoolean(3),rows.getLong(4))):java.util.Optional.<Employee>empty();
                        c.commit();return result;
                    }
                }
            } catch(SQLException|RuntimeException failure){c.rollback();throw failure;}
        } catch(SQLException failure){throw new IllegalStateException("Directory unavailable",failure);}
    }
    @Override public boolean canContact(ChatIdentity actor,String targetSubjectId) {
        Objects.requireNonNull(actor);validate(targetSubjectId,255,false);if(actor.subjectId().equals(targetSubjectId))return false;
        try(var c=dataSource.getConnection();var s=c.prepareStatement("SELECT COUNT(*) FROM msgflow_core_employee WHERE issuer=? AND tenant_id=? AND enabled=TRUE AND subject_id IN (?,?)")) {
            s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,actor.subjectId());s.setString(4,targetSubjectId);
            try(var rows=s.executeQuery()){return rows.next()&&rows.getInt(1)==2;}
        } catch(SQLException failure){throw new IllegalStateException("Directory unavailable",failure);}
    }
    @Override public ContactDirectory.Page search(ChatIdentity actor,String keyword,String after) {
        Objects.requireNonNull(actor);validate(keyword,128,false);if(after!=null)validate(after,255,false);
        String pattern="%"+keyword.replace("!","!!").replace("%","!%").replace("_","!_")+"%";
        String sql="SELECT subject_id,display_name,organization FROM msgflow_core_employee e WHERE e.issuer=? AND e.tenant_id=? AND e.enabled=TRUE AND e.subject_id<>? "
            +"AND EXISTS (SELECT 1 FROM msgflow_core_employee a WHERE a.issuer=e.issuer AND a.tenant_id=e.tenant_id AND a.subject_id=? AND a.enabled=TRUE) "
            +"AND (LOWER(e.display_name) LIKE LOWER(?) ESCAPE '!' OR LOWER(e.organization) LIKE LOWER(?) ESCAPE '!' OR LOWER(e.subject_id) LIKE LOWER(?) ESCAPE '!') "
            +(after==null?"":"AND e.subject_id>? ")+"ORDER BY e.subject_id LIMIT 21";
        try(var c=dataSource.getConnection()) {
            if(!active(c,actor))throw new SecurityException("Directory access denied");
            try(var s=c.prepareStatement(sql)) {
                int i=1;s.setString(i++,actor.issuer());s.setString(i++,actor.tenantId());s.setString(i++,actor.subjectId());s.setString(i++,actor.subjectId());
                s.setString(i++,pattern);s.setString(i++,pattern);s.setString(i++,pattern);if(after!=null)s.setString(i,after);
                var items=new ArrayList<ContactDirectory.Contact>();try(var rows=s.executeQuery()){while(rows.next())items.add(new ContactDirectory.Contact(rows.getString(1),rows.getString(2),rows.getString(3)));}
                boolean more=items.size()>20;var page=more?items.subList(0,20):items;
                return new ContactDirectory.Page(List.copyOf(page),more?page.getLast().subjectId():null);
            }
        } catch(SQLException failure){throw new IllegalStateException("Directory unavailable",failure);}
    }
    private static void validate(String value,int max,boolean allowEmpty){
        if(value==null||(!allowEmpty&&value.isBlank())||value.length()>max||value.chars().anyMatch(Character::isISOControl))throw new IllegalArgumentException("Invalid directory field");
    }
}
