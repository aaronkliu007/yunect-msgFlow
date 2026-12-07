package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.ContactEligibility;
import com.yunect.msgflow.core.api.DirectConversations;
import com.yunect.msgflow.core.api.DirectConversationInfo;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Calendar;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.TimeZone;
import java.util.UUID;
import javax.sql.DataSource;

/** 双方成员和会话在核心数据库内同事务创建，目录由独立受信契约提供。 */
public final class JdbcDirectConversations implements DirectConversations,DirectConversationInfo {
    private final DataSource dataSource;
    private final ContactEligibility directory;
    private final Clock clock;
    private final boolean directoryRequired;
    public JdbcDirectConversations(DataSource dataSource,ContactEligibility directory,Clock clock) {
        this(dataSource,directory,clock,false);
    }
    public JdbcDirectConversations(DataSource dataSource,ContactEligibility directory,Clock clock,boolean directoryRequired) {
        this.dataSource=Objects.requireNonNull(dataSource);this.directory=Objects.requireNonNull(directory);this.clock=Objects.requireNonNull(clock);this.directoryRequired=directoryRequired;
    }
    @Override public Optional<String> open(ChatIdentity actor,String targetSubjectId) {
        Objects.requireNonNull(actor);validate(targetSubjectId);
        if(actor.subjectId().equals(targetSubjectId))throw new IllegalArgumentException("Cannot open a direct conversation with oneself");
        if(!directory.canContact(actor,targetSubjectId))return Optional.empty();
        String first=actor.subjectId().compareTo(targetSubjectId)<0?actor.subjectId():targetSubjectId;
        String second=first.equals(actor.subjectId())?targetSubjectId:actor.subjectId();
        String pair=pairKey(actor,first,second);
        for(int attempt=0;attempt<2;attempt++)try(var connection=dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                if(directoryRequired&&(!EmployeeDirectoryLock.active(connection,actor,first)||!EmployeeDirectoryLock.active(connection,actor,second))) {
                    connection.rollback();return Optional.empty();
                }
                var existing=find(connection,actor,pair,first,second);
                if(existing.isPresent()) {
                    if(!active(connection,actor,existing.get(),first)||!active(connection,actor,existing.get(),second)||!directory.canContact(actor,targetSubjectId)) {
                        connection.rollback();return Optional.empty();
                    }
                    connection.commit();return existing;
                }
                String id=UUID.randomUUID().toString();
                try(var insert=connection.prepareStatement("INSERT INTO msgflow_core_direct (pair_key,issuer,tenant_id,first_subject,second_subject,conversation_id) VALUES (?,?,?,?,?,?)")) {
                    insert.setString(1,pair);insert.setString(2,actor.issuer());insert.setString(3,actor.tenantId());insert.setString(4,first);insert.setString(5,second);insert.setString(6,id);insert.executeUpdate();
                }
                try(var insert=connection.prepareStatement("INSERT INTO msgflow_core_membership (issuer,tenant_id,conversation_id,subject_id,joined_at,history_visible,active) VALUES (?,?,?,?,?,?,?)")) {
                    var now=Timestamp.from(clock.instant().truncatedTo(ChronoUnit.MICROS));
                    for(String subject:new String[]{first,second}) {
                        insert.setString(1,actor.issuer());insert.setString(2,actor.tenantId());insert.setString(3,id);insert.setString(4,subject);
                        insert.setTimestamp(5,now,Calendar.getInstance(TimeZone.getTimeZone("UTC")));insert.setBoolean(6,true);insert.setBoolean(7,true);insert.addBatch();
                    }
                    insert.executeBatch();
                }
                if(!directory.canContact(actor,targetSubjectId)){connection.rollback();return Optional.empty();}
                connection.commit();return Optional.of(id);
            } catch(SQLException failure) {
                connection.rollback();if(attempt==0&&(failure.getErrorCode()==1062||"23505".equals(failure.getSQLState())))continue;
                throw new IllegalStateException("Unable to open direct conversation",failure);
            } catch(RuntimeException failure) {connection.rollback();throw failure;}
        } catch(SQLException failure) {throw new IllegalStateException("Unable to open direct conversation",failure);}
        throw new IllegalStateException("Unable to open direct conversation");
    }
    private static Optional<String> find(Connection connection,ChatIdentity actor,String pair,String first,String second)throws SQLException {
        try(var s=connection.prepareStatement("SELECT issuer,tenant_id,first_subject,second_subject,conversation_id FROM msgflow_core_direct WHERE pair_key=?")) {
            s.setString(1,pair);try(var rows=s.executeQuery()) {
                if(!rows.next())return Optional.empty();
                if(!actor.issuer().equals(rows.getString(1))||!actor.tenantId().equals(rows.getString(2))||!first.equals(rows.getString(3))||!second.equals(rows.getString(4)))
                    throw new IllegalStateException("Direct conversation identity mismatch");
                return Optional.of(rows.getString(5));
            }
        }
    }
    private static boolean active(Connection c,ChatIdentity actor,String conversation,String subject)throws SQLException {
        try(var s=c.prepareStatement("SELECT active FROM msgflow_core_membership WHERE issuer=? AND tenant_id=? AND conversation_id=? AND subject_id=? FOR UPDATE")) {
            s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,conversation);s.setString(4,subject);
            try(var rows=s.executeQuery()){return rows.next()&&rows.getBoolean(1);}
        }
    }
    @Override public Optional<Display> describe(ChatIdentity actor,String conversationId) {
        Objects.requireNonNull(actor);
        if(conversationId==null||conversationId.isBlank()||conversationId.length()>128||conversationId.chars().anyMatch(Character::isISOControl))throw new IllegalArgumentException("Invalid conversation");
        if(!directoryRequired)return Optional.empty();
        String sql="SELECT target.subject_id,target.display_name,target.enabled FROM msgflow_core_direct d "
            +"JOIN msgflow_core_membership p ON p.issuer=d.issuer AND p.tenant_id=d.tenant_id AND p.conversation_id=d.conversation_id AND p.subject_id=? AND p.active=TRUE "
            +"JOIN msgflow_core_employee self ON self.issuer=p.issuer AND self.tenant_id=p.tenant_id AND self.subject_id=p.subject_id AND self.enabled=TRUE "
            +"JOIN msgflow_core_employee target ON target.issuer=d.issuer AND target.tenant_id=d.tenant_id AND target.subject_id=CASE WHEN d.first_subject=? THEN d.second_subject ELSE d.first_subject END "
            +"WHERE d.issuer=? AND d.tenant_id=? AND d.conversation_id=? AND (d.first_subject=? OR d.second_subject=?)";
        try(var c=dataSource.getConnection();var s=c.prepareStatement(sql)) {
            s.setString(1,actor.subjectId());s.setString(2,actor.subjectId());s.setString(3,actor.issuer());s.setString(4,actor.tenantId());s.setString(5,conversationId);s.setString(6,actor.subjectId());s.setString(7,actor.subjectId());
            try(var rows=s.executeQuery()){return rows.next()?Optional.of(new Display(rows.getString(1),rows.getString(2),rows.getBoolean(3))):Optional.empty();}
        } catch(SQLException failure){throw new IllegalStateException("Direct conversation unavailable",failure);}
    }
    private static String pairKey(ChatIdentity actor,String first,String second) {
        try {
            var digest=MessageDigest.getInstance("SHA-256");
            for(var part:new String[]{"msgflow-direct-v1",actor.issuer(),actor.tenantId(),first,second}) {
                byte[] bytes=part.getBytes(StandardCharsets.UTF_8);digest.update(ByteBuffer.allocate(4).putInt(bytes.length).array());digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    private static void validate(String subject) {
        if(subject==null||subject.isBlank()||subject.length()>255||subject.chars().anyMatch(Character::isISOControl))throw new IllegalArgumentException("Invalid target identity");
    }
}
