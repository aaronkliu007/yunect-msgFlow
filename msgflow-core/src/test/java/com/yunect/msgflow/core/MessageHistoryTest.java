package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.MessageHistory.Cursor;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.Instant;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MessageHistoryTest {
    @Test void historyIsMemberScopedAndPagesWithoutLosingEqualTimestampMessages() throws Exception {
        var db = new JdbcDataSource(); db.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        try (Connection c=db.getConnection(); var schema=getClass().getResourceAsStream("/db/core/V1__message_read_model.sql")) {
            RunScript.execute(c,new InputStreamReader(schema,StandardCharsets.UTF_8));
            try(var s=c.createStatement()) {
                s.execute("INSERT INTO msgflow_core_membership VALUES ('https://id.example','t','room','alice', TIMESTAMP '2026-01-02 00:00:00', FALSE, TRUE)");
                s.execute("INSERT INTO msgflow_core_message VALUES ('https://id.example','t','room','old', TIMESTAMP '2026-01-01 00:00:00','hidden','alice'), ('https://id.example','t','room','a', TIMESTAMP '2026-01-02 00:00:00','first','alice'), ('https://id.example','t','room','b', TIMESTAMP '2026-01-02 00:00:00','second','bob'), ('https://id.example','other','room','c', TIMESTAMP '2026-01-03 00:00:00','secret','alice')");
            }
        }
        var actor=new ChatIdentity("https://id.example","t","alice"); var history=new JdbcMessageAccess(db);
        var first=history.listVisibleMessages(actor,"room",1,null).orElseThrow();
        assertEquals(1,first.size()); assertEquals("b",first.getFirst().messageId()); assertEquals("bob",first.getFirst().senderSubjectId());
        var second=history.listVisibleMessages(actor,"room",1,new Cursor(first.getFirst().createdAt(),first.getFirst().messageId())).orElseThrow();
        assertEquals("a",second.getFirst().messageId()); assertEquals("first",second.getFirst().content());
        assertTrue(history.listVisibleMessages(actor,"room",2,new Cursor(second.getFirst().createdAt(),"a")).orElseThrow().isEmpty());
        assertTrue(history.listVisibleMessages(new ChatIdentity(actor.issuer(),"other","alice"),"room",10,null).isEmpty());
        assertTrue(history.listVisibleMessages(new ChatIdentity("https://else.example","t","alice"),"room",10,null).isEmpty());
        try(var c=db.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_membership SET history_visible=TRUE");}
        assertEquals("old",history.listVisibleMessages(actor,"room",10,null).orElseThrow().getLast().messageId());
        try(var c=db.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE");}
        assertTrue(history.listVisibleMessages(actor,"room",10,null).isEmpty());
        assertThrows(IllegalArgumentException.class,()->history.listVisibleMessages(actor,"room",101,null));
        assertThrows(IllegalArgumentException.class,()->history.listVisibleMessages(actor,"room",1,new Cursor(Instant.now(),"")));
    }
    @Test void contextIncludesSurroundingVisibleMessagesAndRejectsHiddenAnchors() throws Exception {
        var db=new JdbcDataSource();db.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=db.getConnection();var schema=getClass().getResourceAsStream("/db/core/V1__message_read_model.sql")){
            RunScript.execute(c,new InputStreamReader(schema,StandardCharsets.UTF_8));try(var s=c.createStatement()){
                s.execute("INSERT INTO msgflow_core_membership VALUES ('https://id.example','t','room','alice',TIMESTAMP '2026-01-02 00:00:00',FALSE,TRUE)");
                s.execute("INSERT INTO msgflow_core_message VALUES ('https://id.example','t','room','hidden',TIMESTAMP '2026-01-01 00:00:00','hidden','bob'),('https://id.example','t','room','a',TIMESTAMP '2026-01-02 00:00:00','first','bob'),('https://id.example','t','room','b',TIMESTAMP '2026-01-02 00:00:00','anchor','alice'),('https://id.example','t','room','c',TIMESTAMP '2026-01-03 00:00:00','next','bob'),('https://id.example','t','room','d',TIMESTAMP '2026-01-04 00:00:00','later','bob')");
            }
        }
        var actor=new ChatIdentity("https://id.example","t","alice");var access=new JdbcMessageAccess(db);
        var context=access.aroundVisibleMessage(actor,"room","b",1).orElseThrow();
        assertEquals(java.util.List.of("c","b","a"),context.items().stream().map(x->x.messageId()).toList());assertTrue(context.hasNewer());assertFalse(context.hasOlder());
        var after=access.listVisibleMessagesAfter(actor,"room",1,new Cursor(Instant.parse("2026-01-02T00:00:00Z"),"b")).orElseThrow();assertEquals(java.util.List.of("c"),after.stream().map(x->x.messageId()).toList());
        var follow=access.listVisibleMessagesAfter(actor,"room",1,new Cursor(after.getFirst().createdAt(),after.getFirst().messageId())).orElseThrow();assertEquals("d",follow.getFirst().messageId());
        var later=access.aroundVisibleMessage(actor,"room","c",1).orElseThrow();assertTrue(later.hasOlder());assertFalse(later.hasNewer());
        assertTrue(access.listVisibleMessagesAfter(new ChatIdentity(actor.issuer(),"t","bob"),"room",1,new Cursor(Instant.parse("2026-01-02T00:00:00Z"),"b")).isEmpty());

        var details=access.visibleMessageDetails(actor,"room",java.util.List.of("c","b")).orElseThrow();assertEquals(java.util.List.of("c","b"),details.stream().map(x->x.messageId()).toList());assertEquals("bob",details.getFirst().senderSubjectId());
        assertTrue(access.visibleMessageDetails(actor,"room",java.util.List.of("b","hidden")).isEmpty());
        assertTrue(access.aroundVisibleMessage(actor,"room","hidden",1).isEmpty());assertTrue(access.aroundVisibleMessage(new ChatIdentity(actor.issuer(),"t","bob"),"room","b",1).isEmpty());
        try(var c=db.getConnection();var s=c.createStatement()){s.execute("UPDATE msgflow_core_membership SET active=FALSE");}assertTrue(access.aroundVisibleMessage(actor,"room","b",1).isEmpty());
    }
    @Test void messageSearchHonorsMembershipHistoryAndLiteralSpecialCharacters() throws Exception {
        var db=new JdbcDataSource();db.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=db.getConnection();var schema=getClass().getResourceAsStream("/db/core/V1__message_read_model.sql")){
            RunScript.execute(c,new InputStreamReader(schema,StandardCharsets.UTF_8));try(var s=c.createStatement()){
                s.execute("INSERT INTO msgflow_core_membership VALUES ('https://id.example','t','room','alice',TIMESTAMP '2026-01-02 00:00:00',FALSE,TRUE),('https://id.example','t','private','bob',TIMESTAMP '2026-01-01 00:00:00',TRUE,TRUE),('https://id.example','t','revoked','alice',TIMESTAMP '2026-01-01 00:00:00',TRUE,FALSE)");
                s.execute("INSERT INTO msgflow_core_message VALUES ('https://id.example','t','room','old',TIMESTAMP '2026-01-01 00:00:00','alpha 100%','bob'),('https://id.example','t','room','a',TIMESTAMP '2026-01-03 00:00:00','alpha 100%','bob'),('https://id.example','t','room','b',TIMESTAMP '2026-01-03 00:00:00','alpha 100X','bob'),('https://id.example','t','private','c',TIMESTAMP '2026-01-04 00:00:00','alpha 100%','bob'),('https://id.example','t','revoked','d',TIMESTAMP '2026-01-05 00:00:00','alpha 100%','bob')");
            }
        }
        var actor=new ChatIdentity("https://id.example","t","alice");var access=new JdbcMessageAccess(db);
        var result=access.searchVisibleMessages(actor,"100%",10,null);assertEquals(java.util.List.of("a"),result.stream().map(x->x.messageId()).toList());
        assertEquals(java.util.List.of("a","b"),access.searchVisibleMessages(actor,"alpha",10,null).stream().map(x->x.messageId()).toList());
        var cursor=new com.yunect.msgflow.core.api.MessageSearch.Cursor(result.getFirst().createdAt(),"room","a");assertEquals(java.util.List.of("b"),access.searchVisibleMessages(actor,"alpha",10,cursor).stream().map(x->x.messageId()).toList());
        assertEquals(java.util.List.of("c"),access.searchVisibleMessages(new ChatIdentity(actor.issuer(),"t","bob"),"100%",10,null).stream().map(x->x.messageId()).toList());
        assertThrows(IllegalArgumentException.class,()->access.searchVisibleMessages(actor," ",10,null));
    }
}
