package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.MessageWriter;
import com.yunect.msgflow.core.api.MessageReplyWriter;
import com.yunect.msgflow.core.api.MessageConflictException;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Calendar;
import java.util.Objects;
import java.util.Optional;
import java.util.TimeZone;
import javax.sql.DataSource;

/** Core-owned message writes. Membership is locked until the write commits. */
public final class JdbcMessageWriter implements MessageWriter, MessageReplyWriter, com.yunect.msgflow.core.api.MessageMentionWriter {
    private final DataSource dataSource;
    private final Clock clock;
    private final boolean directoryRequired;
    private final boolean refreshEventsEnabled;
    private final boolean orderedMessages;
    private final boolean repliesEnabled;
    private final boolean mentionsEnabled;
    public JdbcMessageWriter(DataSource dataSource, Clock clock) {
        this(dataSource,clock,false);
    }
    public JdbcMessageWriter(DataSource dataSource, Clock clock, boolean directoryRequired) {this(dataSource,clock,directoryRequired,false);}
    public JdbcMessageWriter(DataSource dataSource, Clock clock, boolean directoryRequired,boolean refreshEventsEnabled) {this(dataSource,clock,directoryRequired,refreshEventsEnabled,false);}
    public JdbcMessageWriter(DataSource dataSource, Clock clock, boolean directoryRequired,boolean refreshEventsEnabled,boolean orderedMessages) {this(dataSource,clock,directoryRequired,refreshEventsEnabled,orderedMessages,false);}
    public JdbcMessageWriter(DataSource dataSource, Clock clock, boolean directoryRequired,boolean refreshEventsEnabled,boolean orderedMessages,boolean repliesEnabled) {this(dataSource,clock,directoryRequired,refreshEventsEnabled,orderedMessages,repliesEnabled,false);}
    public JdbcMessageWriter(DataSource dataSource, Clock clock, boolean directoryRequired,boolean refreshEventsEnabled,boolean orderedMessages,boolean repliesEnabled,boolean mentionsEnabled) {this.dataSource=Objects.requireNonNull(dataSource);this.clock=Objects.requireNonNull(clock);this.directoryRequired=directoryRequired;this.refreshEventsEnabled=refreshEventsEnabled;this.orderedMessages=orderedMessages;this.repliesEnabled=repliesEnabled;this.mentionsEnabled=mentionsEnabled;}

    @Override public Optional<Receipt> send(ChatIdentity actor, String conversationId, String messageId, String content) {return sendInternal(actor,conversationId,messageId,content,null,java.util.List.of(),false);}
    @Override public Optional<Receipt> sendReply(ChatIdentity actor,String conversationId,String messageId,String content,String replyTo){if(!repliesEnabled)throw new IllegalStateException("Replies disabled");validateId(replyTo);if(replyTo.equals(messageId))throw new IllegalArgumentException("Invalid reply");return sendInternal(actor,conversationId,messageId,content,replyTo,java.util.List.of(),false);}
    @Override public Optional<Receipt> sendMention(ChatIdentity actor,String conversationId,String messageId,String content,String replyTo,java.util.List<String> recipients){
        if(!mentionsEnabled)throw new IllegalStateException("Mentions disabled");
        if(replyTo!=null){if(!repliesEnabled)throw new IllegalStateException("Replies disabled");validateId(replyTo);if(replyTo.equals(messageId))throw new IllegalArgumentException("Invalid reply");}
        if(recipients==null||recipients.size()>20)throw new IllegalArgumentException("Invalid recipients");
        var normalized=new java.util.TreeSet<String>();for(String id:recipients){validateRecipient(id);if(!normalized.add(id))throw new IllegalArgumentException("Duplicate recipient");}
        return sendInternal(actor,conversationId,messageId,content,replyTo,java.util.List.copyOf(normalized),true);
    }
    private Optional<Receipt> sendInternal(ChatIdentity actor, String conversationId, String messageId, String content,String replyTo,java.util.List<String> recipients,boolean groupOnly) {
        Objects.requireNonNull(actor, "actor"); validateId(conversationId); validateId(messageId);
        if (content == null || content.isBlank() || content.length() > 1000) throw new IllegalArgumentException("Invalid message content");
        for (int attempt = 0; attempt < 3; attempt++) {
            try (Connection connection = dataSource.getConnection()) {
                connection.setAutoCommit(false);
                try {
                    if (directoryRequired && !EmployeeDirectoryLock.active(connection,actor,actor.subjectId())) { connection.rollback(); return Optional.empty(); }
                    if (!lockMembership(connection, actor, conversationId)) { connection.rollback(); return Optional.empty(); }
                    if(groupOnly && !isGroup(connection,actor,conversationId)){connection.rollback();return Optional.empty();}
                    for(String target:recipients){if(target.equals(actor.subjectId())||(directoryRequired&&!EmployeeDirectoryLock.active(connection,actor,target))||!lockMembership(connection,new ChatIdentity(actor.issuer(),actor.tenantId(),target),conversationId)){connection.rollback();return Optional.empty();}}
                    var existing = findExisting(connection, actor, conversationId, messageId, content);
                    if(existing.isPresent() && mentionsEnabled && !recipients.equals(existingMentions(connection,actor,conversationId,messageId)))throw new MessageConflictException();
                    if (existing.isPresent() && repliesEnabled && !Objects.equals(replyTo,findReply(connection,actor,conversationId,messageId))) throw new MessageConflictException();
                    if (replyTo!=null && !canSeeReplyTarget(connection,actor,conversationId,replyTo)) {connection.rollback();return Optional.empty();}
                    if (existing.isPresent()) { connection.commit(); return existing; }
                    Instant created = orderedMessages ? reserveTime(connection,actor,conversationId) : clock.instant().truncatedTo(ChronoUnit.MICROS);
                    try (var insert = connection.prepareStatement("INSERT INTO msgflow_core_message "
                            + "(issuer,tenant_id,conversation_id,message_id,created_at,content,sender_subject_id) VALUES (?,?,?,?,?,?,?)")) {
                        insert.setString(1, actor.issuer()); insert.setString(2, actor.tenantId()); insert.setString(3, conversationId);
                        insert.setString(4, messageId); insert.setTimestamp(5, Timestamp.from(created), utc());
                        insert.setString(6, content); insert.setString(7, actor.subjectId()); insert.executeUpdate();
                    }
                    if(replyTo!=null)try(var reply=connection.prepareStatement("INSERT INTO msgflow_core_message_reply (issuer,tenant_id,conversation_id,message_id,referenced_message_id) VALUES (?,?,?,?,?)")){reply.setString(1,actor.issuer());reply.setString(2,actor.tenantId());reply.setString(3,conversationId);reply.setString(4,messageId);reply.setString(5,replyTo);reply.executeUpdate();}
                    for(String target:recipients)try(var mention=connection.prepareStatement("INSERT INTO msgflow_core_message_mention (issuer,tenant_id,conversation_id,message_id,recipient_hash,recipient_subject) VALUES (?,?,?,?,?,?)")){mention.setString(1,actor.issuer());mention.setString(2,actor.tenantId());mention.setString(3,conversationId);mention.setString(4,messageId);mention.setString(5,recipientHash(target));mention.setString(6,target);mention.executeUpdate();}
                    if(refreshEventsEnabled)try(var event=connection.prepareStatement("INSERT INTO msgflow_core_refresh_outbox (event_id,issuer,tenant_id,conversation_id,message_id,created_at,available_at,attempt_count) VALUES (?,?,?,?,?,?,?,0)")) {
                        event.setString(1,java.util.UUID.randomUUID().toString());event.setString(2,actor.issuer());event.setString(3,actor.tenantId());event.setString(4,conversationId);event.setString(5,messageId);
                        event.setTimestamp(6,Timestamp.from(created),utc());event.setTimestamp(7,Timestamp.from(created),utc());event.executeUpdate();
                    }
                    connection.commit();
                    return Optional.of(new Receipt(messageId, created));
                } catch (SQLException failure) {
                    connection.rollback();
                    if (attempt < 2 && (failure.getErrorCode() == 1062 || failure.getErrorCode() == 1213 || "23505".equals(failure.getSQLState()) || "40001".equals(failure.getSQLState()))) continue;
                    throw new IllegalStateException("Message write failed", failure);
                } catch (RuntimeException failure) {
                    connection.rollback(); throw failure;
                }
            } catch (SQLException failure) {
                throw new IllegalStateException("Message write failed", failure);
            }
        }
        throw new IllegalStateException("Message write failed");
    }
    static String recipientHash(String value){try{return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static void validateRecipient(String value){if(value==null||value.isBlank()||value.length()>255||value.chars().anyMatch(Character::isISOControl))throw new IllegalArgumentException("Invalid recipient");}
    private static boolean isGroup(Connection c,ChatIdentity actor,String conversation)throws SQLException{try(var s=c.prepareStatement("SELECT 1 FROM msgflow_core_group WHERE issuer=? AND tenant_id=? AND conversation_id=?")){s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,conversation);try(var r=s.executeQuery()){return r.next();}}}
    private static java.util.List<String> existingMentions(Connection c,ChatIdentity actor,String conversation,String id)throws SQLException{try(var s=c.prepareStatement("SELECT recipient_subject FROM msgflow_core_message_mention WHERE issuer=? AND tenant_id=? AND conversation_id=? AND message_id=?")){s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,conversation);s.setString(4,id);try(var r=s.executeQuery()){var values=new java.util.ArrayList<String>();while(r.next())values.add(r.getString(1));values.sort(String::compareTo);return java.util.List.copyOf(values);}}}
    private Instant reserveTime(Connection c,ChatIdentity actor,String conversation) throws SQLException {
        boolean exists;
        try(var s=c.prepareStatement("SELECT 1 FROM msgflow_core_message_order WHERE issuer=? AND tenant_id=? AND conversation_id=?")){s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,conversation);try(var r=s.executeQuery()){exists=r.next();}}
        if(!exists){
            Timestamp legacy=null;try(var s=c.prepareStatement("SELECT MAX(created_at) FROM msgflow_core_message WHERE issuer=? AND tenant_id=? AND conversation_id=?")){s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,conversation);try(var r=s.executeQuery()){if(r.next())legacy=r.getTimestamp(1,utc());}}
            Instant initial=legacy==null?Instant.parse("1000-01-01T00:00:00Z"):legacy.toInstant();
            try(var s=c.prepareStatement("INSERT INTO msgflow_core_message_order (issuer,tenant_id,conversation_id,last_at) VALUES (?,?,?,?)")){s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,conversation);s.setTimestamp(4,Timestamp.from(initial),utc());s.executeUpdate();}
        }
        Instant previous;try(var s=c.prepareStatement("SELECT last_at FROM msgflow_core_message_order WHERE issuer=? AND tenant_id=? AND conversation_id=? FOR UPDATE")){s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,conversation);try(var r=s.executeQuery()){if(!r.next())throw new SQLException("Message order missing");previous=r.getTimestamp(1,utc()).toInstant();}}
        Instant now=clock.instant().truncatedTo(ChronoUnit.MICROS);Instant next=now.isAfter(previous)?now:previous.plus(1,ChronoUnit.MICROS);
        if(!next.isBefore(Instant.parse("+10000-01-01T00:00:00Z")))throw new IllegalStateException("Message timestamp out of range");
        try(var s=c.prepareStatement("UPDATE msgflow_core_message_order SET last_at=? WHERE issuer=? AND tenant_id=? AND conversation_id=?")){s.setTimestamp(1,Timestamp.from(next),utc());s.setString(2,actor.issuer());s.setString(3,actor.tenantId());s.setString(4,conversation);if(s.executeUpdate()!=1)throw new SQLException("Message order missing");}
        return next;
    }
    private static boolean lockMembership(Connection connection, ChatIdentity actor, String conversation) throws SQLException {
        try (var query = connection.prepareStatement("SELECT active FROM msgflow_core_membership WHERE issuer=? AND tenant_id=? AND conversation_id=? AND subject_id=? FOR UPDATE")) {
            query.setString(1, actor.issuer()); query.setString(2, actor.tenantId()); query.setString(3, conversation); query.setString(4, actor.subjectId());
            try (var result = query.executeQuery()) { return result.next() && result.getBoolean(1); }
        }
    }
    private static String findReply(Connection c,ChatIdentity actor,String conversation,String id)throws SQLException{
        try(var s=c.prepareStatement("SELECT referenced_message_id FROM msgflow_core_message_reply WHERE issuer=? AND tenant_id=? AND conversation_id=? AND message_id=?")){s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,conversation);s.setString(4,id);try(var r=s.executeQuery()){return r.next()?r.getString(1):null;}}
    }
    private static boolean canSeeReplyTarget(Connection c,ChatIdentity actor,String conversation,String id)throws SQLException{
        String sql="SELECT 1 FROM msgflow_core_membership p JOIN msgflow_core_message m ON m.issuer=p.issuer AND m.tenant_id=p.tenant_id AND m.conversation_id=p.conversation_id WHERE p.issuer=? AND p.tenant_id=? AND p.conversation_id=? AND p.subject_id=? AND p.active=TRUE AND m.message_id=? AND (p.history_visible=TRUE OR m.created_at>=p.joined_at)";
        try(var s=c.prepareStatement(sql)){s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,conversation);s.setString(4,actor.subjectId());s.setString(5,id);try(var r=s.executeQuery()){return r.next();}}
    }
    private static Optional<Receipt> findExisting(Connection connection, ChatIdentity actor, String conversation, String id, String content) throws SQLException {
        try (var query = connection.prepareStatement("SELECT sender_subject_id,content,created_at FROM msgflow_core_message WHERE issuer=? AND tenant_id=? AND conversation_id=? AND message_id=?")) {
            query.setString(1, actor.issuer()); query.setString(2, actor.tenantId()); query.setString(3, conversation); query.setString(4, id);
            try (var result = query.executeQuery()) {
                if (!result.next()) return Optional.empty();
                if (!actor.subjectId().equals(result.getString(1)) || !content.equals(result.getString(2))) throw new MessageConflictException();
                return Optional.of(new Receipt(id, result.getTimestamp(3, utc()).toInstant()));
            }
        }
    }
    private static Calendar utc() { return Calendar.getInstance(TimeZone.getTimeZone("UTC")); }
    private static void validateId(String id) {
        if (id == null || id.isBlank() || id.length() > 128 || id.chars().anyMatch(Character::isISOControl)) throw new IllegalArgumentException("Invalid identifier");
    }
}
