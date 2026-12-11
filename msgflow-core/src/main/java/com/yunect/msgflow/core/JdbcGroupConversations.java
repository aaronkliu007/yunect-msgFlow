package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.ContactEligibility;
import com.yunect.msgflow.core.api.GroupConversations;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TimeZone;
import java.util.UUID;
import javax.sql.DataSource;

/** 创建群和所有初始成员为同一事务；重试使用同一标识。 */
public final class JdbcGroupConversations implements GroupConversations {
    private final DataSource source;private final ContactEligibility contacts;private final Clock clock;private final boolean directoryRequired;
    public JdbcGroupConversations(DataSource source,ContactEligibility contacts,Clock clock,boolean directoryRequired){this.source=Objects.requireNonNull(source);this.contacts=Objects.requireNonNull(contacts);this.clock=Objects.requireNonNull(clock);this.directoryRequired=directoryRequired;}
    @Override public Optional<String> create(ChatIdentity actor,String id,String name,List<String> members) {
        Objects.requireNonNull(actor);validate(name,128);if(!name.equals(name.strip()))throw new IllegalArgumentException("Invalid name");
        try {if(id==null||!UUID.fromString(id).toString().equals(id))throw new IllegalArgumentException();}catch(IllegalArgumentException invalid){throw new IllegalArgumentException("Invalid identifier");}
        if(members==null||members.size()<2||members.size()>49)throw new IllegalArgumentException("Invalid members");
        var subjects=new ArrayList<String>();subjects.add(actor.subjectId());
        for(String member:members){validate(member,255);if(subjects.contains(member))throw new IllegalArgumentException("Duplicate member");subjects.add(member);}
        subjects.sort(String::compareTo);
        for(String member:members)if(!contacts.canContact(actor,member))return Optional.empty();
        for(int attempt=0;attempt<2;attempt++)try(var c=source.getConnection()) {
            c.setAutoCommit(false);
            try {
                if(directoryRequired)for(String subject:subjects)if(!EmployeeDirectoryLock.active(c,actor,subject)){c.rollback();return Optional.empty();}
                if(exists(c,actor,id)) {
                    boolean match=matches(c,actor,id,name,subjects);c.commit();if(!match)throw new Conflict();return Optional.of(id);
                }
                try(var s=c.prepareStatement("INSERT INTO msgflow_core_group (issuer,tenant_id,conversation_id,name,owner_subject) VALUES (?,?,?,?,?)")) {
                    s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,id);s.setString(4,name);s.setString(5,actor.subjectId());s.executeUpdate();
                }
                try(var s=c.prepareStatement("INSERT INTO msgflow_core_membership (issuer,tenant_id,conversation_id,subject_id,joined_at,history_visible,active) VALUES (?,?,?,?,?,FALSE,TRUE)")) {
                    var now=Timestamp.from(clock.instant().truncatedTo(ChronoUnit.MICROS));
                    for(String subject:subjects){s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,id);s.setString(4,subject);s.setTimestamp(5,now,Calendar.getInstance(TimeZone.getTimeZone("UTC")));s.addBatch();}s.executeBatch();
                }
                for(String member:members)if(!contacts.canContact(actor,member)){c.rollback();return Optional.empty();}
                c.commit();return Optional.of(id);
            } catch(SQLException failure){c.rollback();if(attempt==0&&(failure.getErrorCode()==1062||"23505".equals(failure.getSQLState())))continue;throw new IllegalStateException("Group unavailable",failure);}
            catch(RuntimeException failure){c.rollback();throw failure;}
        } catch(SQLException failure){throw new IllegalStateException("Group unavailable",failure);}
        throw new IllegalStateException("Group unavailable");
    }
    @Override public Optional<Group> describe(ChatIdentity actor,String id) {
        Objects.requireNonNull(actor);validate(id,128);
        String directory=directoryRequired?" AND EXISTS (SELECT 1 FROM msgflow_core_employee e WHERE e.issuer=p.issuer AND e.tenant_id=p.tenant_id AND e.subject_id=p.subject_id AND e.enabled=TRUE)":"";
        String sql="SELECT g.name FROM msgflow_core_group g JOIN msgflow_core_membership p ON p.issuer=g.issuer AND p.tenant_id=g.tenant_id AND p.conversation_id=g.conversation_id WHERE g.issuer=? AND g.tenant_id=? AND g.conversation_id=? AND p.subject_id=? AND p.active=TRUE"+directory;
        try(var c=source.getConnection();var s=c.prepareStatement(sql)){s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,id);s.setString(4,actor.subjectId());try(var rows=s.executeQuery()){return rows.next()?Optional.of(new Group(id,rows.getString(1))):Optional.empty();}}
        catch(SQLException failure){throw new IllegalStateException("Group unavailable",failure);}
    }
    @Override public Optional<List<Member>> members(ChatIdentity actor,String id){
        Objects.requireNonNull(actor);validate(id,128);
        String directory=directoryRequired?" AND EXISTS (SELECT 1 FROM msgflow_core_employee e WHERE e.issuer=v.issuer AND e.tenant_id=v.tenant_id AND e.subject_id=v.subject_id AND e.enabled=TRUE)":"";
        String name=directoryRequired?"COALESCE(e.display_name,m.subject_id)":"m.subject_id";
        String employee=directoryRequired?" LEFT JOIN msgflow_core_employee e ON e.issuer=m.issuer AND e.tenant_id=m.tenant_id AND e.subject_id=m.subject_id":"";
        String sql="SELECT m.subject_id,g.owner_subject,"+name+" FROM msgflow_core_group g JOIN msgflow_core_membership v ON v.issuer=g.issuer AND v.tenant_id=g.tenant_id AND v.conversation_id=g.conversation_id JOIN msgflow_core_membership m ON m.issuer=g.issuer AND m.tenant_id=g.tenant_id AND m.conversation_id=g.conversation_id"+employee+" WHERE g.issuer=? AND g.tenant_id=? AND g.conversation_id=? AND v.subject_id=? AND v.active=TRUE AND m.active=TRUE"+directory+" ORDER BY m.subject_id";
        try(var c=source.getConnection();var s=c.prepareStatement(sql)){s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,id);s.setString(4,actor.subjectId());try(var r=s.executeQuery()){var result=new ArrayList<Member>();while(r.next())result.add(new Member(r.getString(1),r.getString(3),r.getString(1).equals(r.getString(2))));return result.isEmpty()?Optional.empty():Optional.of(List.copyOf(result));}}
        catch(SQLException failure){throw new IllegalStateException("Group unavailable",failure);}
    }
    @Override public boolean addMember(ChatIdentity actor,String id,String subject){return changeMember(actor,id,subject,true);}
    @Override public boolean removeMember(ChatIdentity actor,String id,String subject){return changeMember(actor,id,subject,false);}
    @Override public boolean transferOwner(ChatIdentity actor,String id,String subject){
        Objects.requireNonNull(actor);validate(id,128);validate(subject,255);if(subject.equals(actor.subjectId()))return false;
        try(var c=source.getConnection()){
            c.setAutoCommit(false);
            try{
                if(directoryRequired){var locks=new ArrayList<>(List.of(actor.subjectId(),subject));locks.sort(String::compareTo);for(String member:locks)if(!EmployeeDirectoryLock.active(c,actor,member)){c.rollback();return false;}}
                try(var s=c.prepareStatement("SELECT g.owner_subject FROM msgflow_core_group g JOIN msgflow_core_membership v ON v.issuer=g.issuer AND v.tenant_id=g.tenant_id AND v.conversation_id=g.conversation_id WHERE g.issuer=? AND g.tenant_id=? AND g.conversation_id=? AND v.subject_id=? AND v.active=TRUE FOR UPDATE")){
                    s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,id);s.setString(4,actor.subjectId());try(var r=s.executeQuery()){if(!r.next()||!actor.subjectId().equals(r.getString(1))){c.rollback();return false;}}
                }
                try(var s=c.prepareStatement("SELECT active FROM msgflow_core_membership WHERE issuer=? AND tenant_id=? AND conversation_id=? AND subject_id=? FOR UPDATE")){
                    s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,id);s.setString(4,subject);try(var r=s.executeQuery()){if(!r.next()||!r.getBoolean(1)){c.rollback();return false;}}
                }
                try(var s=c.prepareStatement("UPDATE msgflow_core_group SET owner_subject=? WHERE issuer=? AND tenant_id=? AND conversation_id=? AND owner_subject=?")){
                    s.setString(1,subject);s.setString(2,actor.issuer());s.setString(3,actor.tenantId());s.setString(4,id);s.setString(5,actor.subjectId());if(s.executeUpdate()!=1){c.rollback();return false;}
                }
                c.commit();return true;
            }catch(SQLException|RuntimeException failure){c.rollback();throw failure;}
        }catch(SQLException failure){throw new IllegalStateException("Group unavailable",failure);}
    }
    @Override public boolean leave(ChatIdentity actor,String id){
        Objects.requireNonNull(actor);validate(id,128);
        try(var c=source.getConnection()){
            c.setAutoCommit(false);
            try{
                if(directoryRequired&&!EmployeeDirectoryLock.active(c,actor,actor.subjectId())){c.rollback();return false;}
                try(var s=c.prepareStatement("SELECT g.owner_subject FROM msgflow_core_group g JOIN msgflow_core_membership v ON v.issuer=g.issuer AND v.tenant_id=g.tenant_id AND v.conversation_id=g.conversation_id WHERE g.issuer=? AND g.tenant_id=? AND g.conversation_id=? AND v.subject_id=? AND v.active=TRUE FOR UPDATE")){
                    s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,id);s.setString(4,actor.subjectId());
                    try(var r=s.executeQuery()){if(!r.next()||actor.subjectId().equals(r.getString(1))){c.rollback();return false;}}
                }
                try(var s=c.prepareStatement("UPDATE msgflow_core_membership SET active=FALSE WHERE issuer=? AND tenant_id=? AND conversation_id=? AND subject_id=? AND active=TRUE")){
                    s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,id);s.setString(4,actor.subjectId());if(s.executeUpdate()!=1){c.rollback();return false;}
                }
                c.commit();return true;
            }catch(SQLException|RuntimeException failure){c.rollback();throw failure;}
        }catch(SQLException failure){throw new IllegalStateException("Group unavailable",failure);}
    }
    private boolean changeMember(ChatIdentity actor,String id,String subject,boolean adding){
        Objects.requireNonNull(actor);validate(id,128);validate(subject,255);if(subject.equals(actor.subjectId()))return false;
        if(adding&&!contacts.canContact(actor,subject))return false;
        try(var c=source.getConnection()){
            c.setAutoCommit(false);
            try{
                if(directoryRequired){var locks=new ArrayList<>(List.of(actor.subjectId(),subject));locks.sort(String::compareTo);for(String member:locks)if((adding||member.equals(actor.subjectId()))&&!EmployeeDirectoryLock.active(c,actor,member)){c.rollback();return false;}}
                try(var s=c.prepareStatement("SELECT g.owner_subject FROM msgflow_core_group g JOIN msgflow_core_membership v ON v.issuer=g.issuer AND v.tenant_id=g.tenant_id AND v.conversation_id=g.conversation_id WHERE g.issuer=? AND g.tenant_id=? AND g.conversation_id=? AND v.subject_id=? AND v.active=TRUE FOR UPDATE")){
                    s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,id);s.setString(4,actor.subjectId());try(var r=s.executeQuery()){if(!r.next()||!actor.subjectId().equals(r.getString(1))){c.rollback();return false;}}
                }
                if(adding){
                    boolean exists=false,active=false;try(var s=c.prepareStatement("SELECT active FROM msgflow_core_membership WHERE issuer=? AND tenant_id=? AND conversation_id=? AND subject_id=?")){s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,id);s.setString(4,subject);try(var r=s.executeQuery()){if(r.next()){exists=true;active=r.getBoolean(1);}}}
                    if(!active){try(var s=c.prepareStatement("SELECT COUNT(*) FROM msgflow_core_membership WHERE issuer=? AND tenant_id=? AND conversation_id=? AND active=TRUE")){s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,id);try(var r=s.executeQuery()){r.next();if(r.getInt(1)>=50){c.rollback();return false;}}}
                        String sql=exists?"UPDATE msgflow_core_membership SET joined_at=?,history_visible=FALSE,active=TRUE WHERE issuer=? AND tenant_id=? AND conversation_id=? AND subject_id=?":"INSERT INTO msgflow_core_membership (joined_at,issuer,tenant_id,conversation_id,subject_id,history_visible,active) VALUES (?,?,?,?,?,FALSE,TRUE)";
                        try(var s=c.prepareStatement(sql)){s.setTimestamp(1,Timestamp.from(clock.instant().truncatedTo(ChronoUnit.MICROS)),Calendar.getInstance(TimeZone.getTimeZone("UTC")));s.setString(2,actor.issuer());s.setString(3,actor.tenantId());s.setString(4,id);s.setString(5,subject);s.executeUpdate();}
                    }
                    if(!contacts.canContact(actor,subject)){c.rollback();return false;}
                }else try(var s=c.prepareStatement("UPDATE msgflow_core_membership SET active=FALSE WHERE issuer=? AND tenant_id=? AND conversation_id=? AND subject_id=? AND active=TRUE")){s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,id);s.setString(4,subject);if(s.executeUpdate()!=1){c.rollback();return false;}}
                c.commit();return true;
            }catch(SQLException|RuntimeException failure){c.rollback();throw failure;}
        }catch(SQLException failure){throw new IllegalStateException("Group unavailable",failure);}
    }
    private boolean exists(Connection c,ChatIdentity actor,String id)throws SQLException {
        try(var s=c.prepareStatement("SELECT conversation_id FROM msgflow_core_group WHERE issuer=? AND tenant_id=? AND conversation_id=? FOR UPDATE")){s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,id);try(var rows=s.executeQuery()){return rows.next();}}
    }
    private boolean matches(Connection c,ChatIdentity actor,String id,String name,List<String> subjects)throws SQLException {
        try(var s=c.prepareStatement("SELECT name,owner_subject FROM msgflow_core_group WHERE issuer=? AND tenant_id=? AND conversation_id=?")){s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,id);try(var r=s.executeQuery()){if(!r.next()||!name.equals(r.getString(1))||!actor.subjectId().equals(r.getString(2)))return false;}}
        var actual=new ArrayList<String>();
        try(var s=c.prepareStatement("SELECT subject_id,active FROM msgflow_core_membership WHERE issuer=? AND tenant_id=? AND conversation_id=?")){s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,id);try(var rows=s.executeQuery()){while(rows.next()){if(!rows.getBoolean(2))return false;actual.add(rows.getString(1));}}}
        actual.sort(String::compareTo);return actual.equals(subjects);
    }
    private static void validate(String value,int max){if(value==null||value.isBlank()||value.length()>max||value.chars().anyMatch(Character::isISOControl))throw new IllegalArgumentException("Invalid value");}
}
