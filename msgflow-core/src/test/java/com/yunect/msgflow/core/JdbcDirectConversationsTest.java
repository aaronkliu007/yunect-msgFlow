package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.ContactEligibility;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class JdbcDirectConversationsTest {
    private final ChatIdentity alice=new ChatIdentity("https://id.test","tenant","alice");
    private final ChatIdentity bob=new ChatIdentity("https://id.test","tenant","bob");
    private final AtomicBoolean eligible=new AtomicBoolean(true);
    private JdbcDataSource dataSource;
    private JdbcDirectConversations chats;

    @BeforeEach void setup() throws Exception {
        dataSource=new JdbcDataSource();dataSource.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000");
        try(var c=dataSource.getConnection()) {
            for(var path:java.util.List.of("/db/core/V1__message_read_model.sql","/db/core/V2__direct_conversation.sql"))
                try(var in=getClass().getResourceAsStream(path)){assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}
        }
        ContactEligibility directory=(actor,subject)->eligible.get();
        chats=new JdbcDirectConversations(dataSource,directory,Clock.fixed(Instant.parse("2026-12-02T03:00:00Z"),ZoneOffset.UTC));
    }
    @Test void bothEmployeesOpenSameConversationAndCanExchangeMessages() {
        String id=chats.open(alice,"bob").orElseThrow();assertEquals(id,chats.open(bob,"alice").orElseThrow());
        var writer=new JdbcMessageWriter(dataSource,Clock.systemUTC());var reader=new JdbcMessageAccess(dataSource);
        assertTrue(writer.send(alice,id,"message","hello").isPresent());
        assertEquals("hello",reader.readVisiblePreview(bob,id,"message").orElseThrow());
        assertTrue(reader.readVisiblePreview(new ChatIdentity(alice.issuer(),"other","bob"),id,"message").isEmpty());
        assertTrue(reader.readVisiblePreview(new ChatIdentity("https://other.test","tenant","bob"),id,"message").isEmpty());
    }
    @Test void concurrentOppositeRequestsCreateOneConversationAndTwoMemberships() throws Exception {
        try(var pool=Executors.newFixedThreadPool(8)) {
            var latch=new java.util.concurrent.CountDownLatch(1);var results=new java.util.ArrayList<java.util.concurrent.Future<String>>();
            for(int n=0;n<8;n++){boolean first=n%2==0;results.add(pool.submit(()->{latch.await();return chats.open(first?alice:bob,first?"bob":"alice").orElseThrow();}));}
            latch.countDown();var ids=new java.util.HashSet<String>();for(var result:results)ids.add(result.get());assertEquals(1,ids.size());
        }
        try(var c=dataSource.getConnection();var s=c.createStatement()) {
            try(var rows=s.executeQuery("SELECT COUNT(*) FROM msgflow_core_direct")){rows.next();assertEquals(1,rows.getInt(1));}
            try(var rows=s.executeQuery("SELECT COUNT(*) FROM msgflow_core_membership")){rows.next();assertEquals(2,rows.getInt(1));}
        }
    }
    @Test void eligibilityAndCurrentMembershipAreRecheckedWithoutReactivation() throws Exception {
        assertThrows(IllegalArgumentException.class,()->chats.open(alice,"alice"));
        eligible.set(false);assertTrue(chats.open(alice,"bob").isEmpty());eligible.set(true);
        var id=chats.open(alice,"bob").orElseThrow();
        eligible.set(false);assertTrue(chats.open(alice,"bob").isEmpty());eligible.set(true);
        try(var c=dataSource.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE WHERE subject_id='bob'");}
        assertTrue(chats.open(alice,"bob").isEmpty());assertTrue(chats.open(bob,"alice").isEmpty());
        assertTrue(new JdbcMessageWriter(dataSource,Clock.systemUTC()).send(bob,id,"m","x").isEmpty());
    }
    @Test void failedMemberInsertRollsBackConversationAndBothMemberships() throws Exception {
        try(var c=dataSource.getConnection();var s=c.createStatement()){s.execute("ALTER TABLE msgflow_core_membership ADD CONSTRAINT reject_bob CHECK (subject_id <> 'bob')");}
        assertThrows(IllegalStateException.class,()->chats.open(alice,"bob"));
        try(var c=dataSource.getConnection();var s=c.createStatement()) {
            for(var table:java.util.List.of("msgflow_core_direct","msgflow_core_membership"))try(var rows=s.executeQuery("SELECT COUNT(*) FROM "+table)){rows.next();assertEquals(0,rows.getInt(1));}
        }
    }
    @Test void directoryRevocationOrFailureDuringCreationRollsBackBothMembers() throws Exception {
        var count=new java.util.concurrent.atomic.AtomicInteger();
        var revoked=new JdbcDirectConversations(dataSource,(actor,target)->count.incrementAndGet()==1,Clock.systemUTC());
        assertTrue(revoked.open(alice,"bob").isEmpty());
        var failing=new JdbcDirectConversations(dataSource,(actor,target)->{if(count.incrementAndGet()>3)throw new IllegalStateException("directory unavailable");return true;},Clock.systemUTC());
        assertThrows(IllegalStateException.class,()->failing.open(alice,"bob"));
        try(var c=dataSource.getConnection();var s=c.createStatement()) {
            for(var table:java.util.List.of("msgflow_core_direct","msgflow_core_membership"))try(var rows=s.executeQuery("SELECT COUNT(*) FROM "+table)){rows.next();assertEquals(0,rows.getInt(1));}
        }
    }
    @Test void samePairInAnotherTenantGetsDifferentConversation() {
        var first=chats.open(alice,"bob").orElseThrow();
        var other=chats.open(new ChatIdentity(alice.issuer(),"other","alice"),"bob").orElseThrow();assertNotEquals(first,other);
    }
}
