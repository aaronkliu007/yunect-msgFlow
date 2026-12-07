package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class JoinedConversationsTest {
    @Test void returnsOnlyCurrentMembershipInIdentityScopeAndPaginates() throws Exception {
        var db=new JdbcDataSource();db.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=db.getConnection();var schema=getClass().getResourceAsStream("/db/core/V1__message_read_model.sql")) {
            RunScript.execute(c,new InputStreamReader(schema,StandardCharsets.UTF_8));
            try(var s=c.createStatement()) {s.execute("INSERT INTO msgflow_core_membership VALUES "
                + "('https://id.test','t','alpha','alice',TIMESTAMP '2026-01-01 00:00:00',FALSE,TRUE),"
                + "('https://id.test','t','beta','alice',TIMESTAMP '2026-01-01 00:00:00',FALSE,TRUE),"
                + "('https://id.test','t','gone','alice',TIMESTAMP '2026-01-01 00:00:00',FALSE,FALSE),"
                + "('https://id.test','other','secret','alice',TIMESTAMP '2026-01-01 00:00:00',FALSE,TRUE),"
                + "('https://id.test','t','private','bob',TIMESTAMP '2026-01-01 00:00:00',FALSE,TRUE)");}
        }
        var directory=new JdbcMessageAccess(db);var actor=new ChatIdentity("https://id.test","t","alice");
        assertEquals(List.of("alpha"),directory.listJoinedConversations(actor,1,null));
        assertEquals(List.of("beta"),directory.listJoinedConversations(actor,10,"alpha"));
        assertEquals(List.of("private"),directory.listJoinedConversations(new ChatIdentity(actor.issuer(),"t","bob"),10,null));
        assertEquals(List.of(),directory.listJoinedConversations(new ChatIdentity("https://other.test","t","alice"),10,null));
        assertThrows(IllegalArgumentException.class,()->directory.listJoinedConversations(actor,101,null));
    }
    @Test void recentOrderingUsesOnlyVisibleMessagesAndPagesDeterministically() throws Exception {
        var db=new JdbcDataSource();db.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=db.getConnection();var schema=getClass().getResourceAsStream("/db/core/V1__message_read_model.sql")) {
            RunScript.execute(c,new InputStreamReader(schema,StandardCharsets.UTF_8));
            try(var s=c.createStatement()) {
                s.execute("INSERT INTO msgflow_core_membership VALUES ('https://id.test','t','a','alice',TIMESTAMP '2026-01-02 00:00:00',FALSE,TRUE),('https://id.test','t','b','alice',TIMESTAMP '2026-01-02 00:00:00',FALSE,TRUE),('https://id.test','t','c','alice',TIMESTAMP '2026-01-02 00:00:00',FALSE,TRUE),('https://id.test','t','d','alice',TIMESTAMP '2026-01-02 00:00:00',FALSE,TRUE),('https://id.test','t','secret','bob',TIMESTAMP '2026-01-02 00:00:00',TRUE,TRUE),('https://id.test','t','removed','alice',TIMESTAMP '2026-01-02 00:00:00',TRUE,FALSE)");
                s.execute("INSERT INTO msgflow_core_message VALUES ('https://id.test','t','a','1',TIMESTAMP '2026-01-03 00:00:00','a','alice'),('https://id.test','t','b','2',TIMESTAMP '2026-01-04 00:00:00','b','alice'),('https://id.test','t','c','3',TIMESTAMP '2026-01-01 00:00:00','hidden','bob'),('https://id.test','t','secret','4',TIMESTAMP '2026-01-05 00:00:00','private','bob')");
            }
        }
        var access=new JdbcMessageAccess(db);var alice=new ChatIdentity("https://id.test","t","alice");
        var first=access.listRecentConversations(alice,2,null);assertEquals(List.of("b","a"),first.stream().map(x->x.conversationId()).toList());
        var last=first.getLast();var next=access.listRecentConversations(alice,2,new com.yunect.msgflow.core.api.RecentConversations.Cursor(last.activityAt(),last.conversationId()));
        assertEquals(List.of("c","d"),next.stream().map(x->x.conversationId()).toList());
        assertEquals(java.time.Instant.parse("2026-01-02T00:00:00Z"),next.getFirst().activityAt());
        var tie=next.getFirst();assertEquals(List.of("d"),access.listRecentConversations(alice,2,new com.yunect.msgflow.core.api.RecentConversations.Cursor(tie.activityAt(),tie.conversationId())).stream().map(x->x.conversationId()).toList());
        assertEquals(List.of("secret"),access.listRecentConversations(new ChatIdentity("https://id.test","t","bob"),10,null).stream().map(x->x.conversationId()).toList());
    }
}
