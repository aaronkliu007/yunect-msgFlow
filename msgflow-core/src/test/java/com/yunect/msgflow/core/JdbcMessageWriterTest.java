package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class JdbcMessageWriterTest {
    private final ChatIdentity actor = new ChatIdentity("https://id.test", "tenant-a", "employee");
    private JdbcDataSource dataSource;
    private JdbcMessageWriter writer;
    private final Instant now = Instant.parse("2026-12-02T03:00:00Z");

    @BeforeEach void setup() throws Exception {
        dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000");
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement();
             var reader = new InputStreamReader(getClass().getResourceAsStream("/db/core/V1__message_read_model.sql"), StandardCharsets.UTF_8)) {
            RunScript.execute(c, reader);
            s.execute("INSERT INTO msgflow_core_membership VALUES ('https://id.test','tenant-a','room','employee', TIMESTAMP '2026-12-02 02:00:00', FALSE, TRUE)");
        }
        writer = new JdbcMessageWriter(dataSource, Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test void memberSendsAndRetriesWithoutCreatingDuplicates() throws Exception {
        var first = writer.send(actor, "room", "message-1", "hello").orElseThrow();
        assertEquals(now, first.createdAt());
        assertEquals(first, writer.send(actor, "room", "message-1", "hello").orElseThrow());
        assertEquals("hello", new JdbcMessageAccess(dataSource).readVisiblePreview(actor, "room", "message-1").orElseThrow());
        assertThrows(IllegalStateException.class, () -> writer.send(actor, "room", "message-1", "changed"));
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement(); var rows = s.executeQuery("SELECT COUNT(*) FROM msgflow_core_message")) {
            assertTrue(rows.next()); assertEquals(1, rows.getInt(1));
        }
    }
    @Test void revokedOrDifferentTenantCannotWriteOrRetry() throws Exception {
        assertTrue(writer.send(new ChatIdentity("https://id.test", "tenant-b", "employee"), "room", "message-1", "hello").isEmpty());
        writer.send(actor, "room", "message-1", "hello").orElseThrow();
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) { s.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE"); }
        assertTrue(writer.send(actor, "room", "message-1", "hello").isEmpty());
        assertTrue(writer.send(actor, "room", "message-2", "hello").isEmpty());
    }
    @Test void concurrentRetriesReturnOneCommittedMessage() throws Exception {
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> writer.send(actor, "room", "same", "hello").orElseThrow());
            var b = pool.submit(() -> writer.send(actor, "room", "same", "hello").orElseThrow());
            assertEquals(a.get(), b.get());
        }
    }
    @Test void messageAndRefreshEventCommitTogetherAndRetryDoesNotDuplicate() throws Exception {
        try(var c=dataSource.getConnection();var reader=new InputStreamReader(getClass().getResourceAsStream("/db/core/V6__message_refresh_outbox.sql"),StandardCharsets.UTF_8)){RunScript.execute(c,reader);}
        var withEvents=new JdbcMessageWriter(dataSource,Clock.fixed(now,ZoneOffset.UTC),false,true);
        var receipt=withEvents.send(actor,"room","message-1","私密正文").orElseThrow();
        assertEquals(receipt,withEvents.send(actor,"room","message-1","私密正文").orElseThrow());
        assertTrue(withEvents.send(new ChatIdentity(actor.issuer(),"other","employee"),"room","message-2","secret").isEmpty());
        try(var c=dataSource.getConnection();var s=c.createStatement();var rows=s.executeQuery("SELECT issuer,tenant_id,conversation_id,message_id FROM msgflow_core_refresh_outbox")){
            assertTrue(rows.next());assertEquals(actor.issuer(),rows.getString(1));assertEquals(actor.tenantId(),rows.getString(2));assertEquals("room",rows.getString(3));assertEquals("message-1",rows.getString(4));assertFalse(rows.next());
        }
    }
    @Test void missingRefreshStorageRollsBackTheMessage() throws Exception {
        var withEvents=new JdbcMessageWriter(dataSource,Clock.fixed(now,ZoneOffset.UTC),false,true);
        assertThrows(IllegalStateException.class,()->withEvents.send(actor,"room","message-1","hello"));
        try(var c=dataSource.getConnection();var s=c.createStatement();var rows=s.executeQuery("SELECT COUNT(*) FROM msgflow_core_message")){assertTrue(rows.next());assertEquals(0,rows.getInt(1));}
    }
    @Test void sequencedMessagesStayUnreadEvenWhenTheClockMovesBackwards() throws Exception {
        try(var c=dataSource.getConnection()){for(String file:new String[]{"V8__message_read_state.sql","V9__message_order.sql"})try(var reader=new InputStreamReader(getClass().getResourceAsStream("/db/core/"+file),StandardCharsets.UTF_8)){RunScript.execute(c,reader);}try(var s=c.createStatement()){s.execute("INSERT INTO msgflow_core_membership VALUES ('https://id.test','tenant-a','room','other',TIMESTAMP '2026-12-02 02:00:00',FALSE,TRUE)");}}
        var reader=new JdbcMessageReadState(dataSource,false);var other=new ChatIdentity(actor.issuer(),actor.tenantId(),"other");
        var newer=new JdbcMessageWriter(dataSource,Clock.fixed(now,ZoneOffset.UTC),false,false,true);var older=new JdbcMessageWriter(dataSource,Clock.fixed(now.minusSeconds(60),ZoneOffset.UTC),false,false,true);
        var first=newer.send(actor,"room","z","first").orElseThrow();assertTrue(reader.markRead(other,"room","z"));
        var late=older.send(actor,"room","a","late").orElseThrow();assertTrue(late.createdAt().isAfter(first.createdAt()));assertEquals(1,reader.unreadCount(other,"room").orElseThrow());
    }
    @Test void replyIsAtomicAuthorizedAndRetryKeepsTheTarget() throws Exception {
        try(var c=dataSource.getConnection();var reader=new InputStreamReader(getClass().getResourceAsStream("/db/core/V10__message_reply.sql"),StandardCharsets.UTF_8)){RunScript.execute(c,reader);}
        var writer=new JdbcMessageWriter(dataSource,Clock.fixed(now,ZoneOffset.UTC),false,false,false,true);
        writer.send(actor,"room","source","original").orElseThrow();var result=writer.sendReply(actor,"room","answer","answer text","source").orElseThrow();assertEquals(result,writer.sendReply(actor,"room","answer","answer text","source").orElseThrow());
        assertThrows(IllegalStateException.class,()->writer.sendReply(actor,"room","answer","answer text","other"));assertThrows(IllegalStateException.class,()->writer.send(actor,"room","answer","answer text"));
        assertTrue(writer.sendReply(actor,"room","denied","answer text","missing").isEmpty());assertTrue(new JdbcMessageAccess(dataSource).readVisiblePreview(actor,"room","denied").isEmpty());
        assertTrue(writer.sendReply(new ChatIdentity(actor.issuer(),"tenant-b","employee"),"room","foreign","answer","source").isEmpty());
        var access=new JdbcMessageAccess(dataSource);var refs=access.visibleReplyReferences(actor,"room",java.util.List.of("answer")).getFirst();assertEquals("source",refs.targetMessageId());assertEquals("original",refs.content());
        assertTrue(access.visibleReplyReferences(new ChatIdentity(actor.issuer(),"tenant-b","employee"),"room",java.util.List.of("answer")).isEmpty());
        try(var c=dataSource.getConnection();var s=c.createStatement()){s.execute("UPDATE msgflow_core_message SET created_at=TIMESTAMP '2026-12-02 02:30:00' WHERE message_id='source'");s.execute("UPDATE msgflow_core_membership SET joined_at=TIMESTAMP '2026-12-02 02:45:00'");}
        var hidden=access.visibleReplyReferences(actor,"room",java.util.List.of("answer")).getFirst();assertNull(hidden.targetMessageId());assertNull(hidden.content());assertNull(hidden.senderSubjectId());

    }
    @Test void missingReplyStorageRollsBackTheMessage() {
        writer.send(actor,"room","source","original").orElseThrow();
        var withReplies=new JdbcMessageWriter(dataSource,Clock.fixed(now,ZoneOffset.UTC),false,false,false,true);
        assertThrows(IllegalStateException.class,()->withReplies.sendReply(actor,"room","answer","reply","source"));
        assertTrue(new JdbcMessageAccess(dataSource).readVisiblePreview(actor,"room","answer").isEmpty());
    }
}
