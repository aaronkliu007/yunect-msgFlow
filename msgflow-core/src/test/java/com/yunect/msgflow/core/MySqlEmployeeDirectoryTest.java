package com.yunect.msgflow.core;

import com.mysql.cj.jdbc.MysqlDataSource;
import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.EmployeeDirectory;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="msgflow.mysql-directory-test",matches="true")
class MySqlEmployeeDirectoryTest {
    @Test void directoryRolesAndConcurrentDisableEnforceCurrentProductPermissions() throws Exception {
        var url=System.getenv("MSGFLOW_TEST_MYSQL_URL");
        if(url==null||!url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/msgflow_test(?:\\?.*)?"))throw new IllegalArgumentException("Expected isolated local test database");
        var ds=new MysqlDataSource();ds.setURL(url);ds.setUser(System.getenv("MSGFLOW_TEST_MYSQL_USER"));ds.setPassword(System.getenv("MSGFLOW_TEST_MYSQL_PASSWORD"));
        try(var c=ds.getConnection()) {for(var path:List.of("/db/core/mysql/V1__message_read_model.sql","/db/core/mysql/V2__direct_conversation.sql","/db/core/mysql/V3__employee_directory.sql","/db/core/mysql/V4__directory_roles.sql","/db/core/mysql/V5__directory_audit.sql","/db/core/mysql/V6__message_refresh_outbox.sql","/db/core/mysql/V7__group_conversation.sql"))
            try(var in=getClass().getResourceAsStream(path)){assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}}
        var admin=new ChatIdentity("https://id.test","tenant","admin");var alice=new ChatIdentity("https://id.test","tenant","alice");var bob=new ChatIdentity("https://id.test","tenant","bob");
        var roles=new JdbcDirectoryAdministrators(ds,a->true,a->a.equals(admin));var directory=new JdbcEmployeeDirectory(ds,roles);
        directory.save(admin,new EmployeeDirectory.Employee("alice","小王","研发",true,0));directory.save(admin,new EmployeeDirectory.Employee("bob","小李","研发",true,0));
        roles.set(admin,"alice",true);assertTrue(roles.canManage(alice));roles.set(admin,"alice",true);assertTrue(roles.status(admin,"alice").assigned());
        var chats=new JdbcDirectConversations(ds,directory,Clock.systemUTC(),true);String room=chats.open(alice,"bob").orElseThrow();
        assertEquals("bob",chats.describe(alice,room).orElseThrow().subjectId());assertEquals("小李",chats.describe(alice,room).orElseThrow().displayName());
        assertTrue(chats.describe(new ChatIdentity(alice.issuer(),"other","alice"),room).isEmpty());
        var withEvents=new JdbcMessageWriter(ds,Clock.systemUTC(),true,true);var first=withEvents.send(alice,room,"refresh-1","私密正文").orElseThrow();
        assertEquals(first,withEvents.send(alice,room,"refresh-1","私密正文").orElseThrow());
        try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT COUNT(*) FROM msgflow_core_refresh_outbox")){assertTrue(r.next());assertEquals(1,r.getInt(1));}
        var locked=new CountDownLatch(1);var release=new CountDownLatch(1);
        Clock blocked=new Clock(){public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId zone){return this;}
            public Instant instant(){locked.countDown();try{if(!release.await(5,TimeUnit.SECONDS))throw new IllegalStateException("test timeout");}catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new IllegalStateException(interrupted);}return Instant.now();}};
        try(var pool=Executors.newFixedThreadPool(2)) {
            var send=pool.submit(()->new JdbcMessageWriter(ds,blocked,true).send(bob,room,"one","hello"));assertTrue(locked.await(5,TimeUnit.SECONDS));
            var disable=pool.submit(()->directory.save(admin,new EmployeeDirectory.Employee("bob","小李","研发",false,1)));
            try{assertThrows(TimeoutException.class,()->disable.get(250,TimeUnit.MILLISECONDS));}finally{release.countDown();}
            assertTrue(send.get().isPresent());assertFalse(disable.get().enabled());
        }
        assertTrue(new JdbcMessageAccess(ds,true).readVisiblePreview(bob,room,"one").isEmpty());
        assertFalse(chats.describe(alice,room).orElseThrow().enabled());assertTrue(chats.describe(bob,room).isEmpty());
        var queueTime=Instant.now().plusSeconds(1);var queue=new JdbcMessageRefreshQueue(ds,Clock.fixed(queueTime,ZoneOffset.UTC),true);
        try(var pool=Executors.newFixedThreadPool(2)){
            var start=new CountDownLatch(1);var a=pool.submit(()->{start.await();return queue.claim();});var b=pool.submit(()->{start.await();return queue.claim();});start.countDown();
            var claims=java.util.stream.Stream.of(a.get(),b.get()).flatMap(java.util.Optional::stream).toList();assertEquals(1,claims.size());
            assertEquals(List.of(alice),queue.recipients(claims.getFirst()).orElseThrow());
            var later=new JdbcMessageRefreshQueue(ds,Clock.fixed(queueTime.plusSeconds(31),ZoneOffset.UTC),true);var renewed=later.claim().orElseThrow();
            assertFalse(later.complete(claims.getFirst()));assertTrue(later.complete(renewed));
        }
        assertTrue(new JdbcMessageWriter(ds,Clock.systemUTC(),true).send(bob,room,"two","blocked").isEmpty());
        assertTrue(chats.open(alice,"bob").isEmpty());roles.set(admin,"alice",false);assertFalse(roles.canManage(alice));
        directory.save(admin,new EmployeeDirectory.Employee("bob","小李","研发",true,2));
        directory.save(admin,new EmployeeDirectory.Employee("charlie","小陈","研发",true,0));
        String group=java.util.UUID.randomUUID().toString();
        assertEquals(group,new JdbcGroupConversations(ds,directory,Clock.systemUTC(),true).create(alice,group,"Team",List.of("bob","charlie")).orElseThrow());
        var groupTime=Instant.now().plusSeconds(1);new JdbcMessageWriter(ds,Clock.fixed(groupTime,ZoneOffset.UTC),true,true).send(alice,group,"group-refresh","群聊正文").orElseThrow();
        var groupQueue=new JdbcMessageRefreshQueue(ds,Clock.fixed(groupTime,ZoneOffset.UTC),true,true);var groupClaim=groupQueue.claim().orElseThrow();
        assertEquals(List.of("alice","bob","charlie"),groupQueue.recipients(groupClaim).orElseThrow().stream().map(ChatIdentity::subjectId).toList());
        directory.save(admin,new EmployeeDirectory.Employee("bob","小李","研发",false,3));
        var refreshed=new JdbcMessageRefreshQueue(ds,Clock.fixed(groupTime.plusSeconds(20),ZoneOffset.UTC),true,true);
        assertEquals(List.of("alice","charlie"),refreshed.recipients(groupClaim).orElseThrow().stream().map(ChatIdentity::subjectId).toList());
        assertTrue(new JdbcMessageRefreshQueue(ds,Clock.fixed(groupTime.plusSeconds(31),ZoneOffset.UTC),true,true).claim().isEmpty());
        var laterGroup=new JdbcMessageRefreshQueue(ds,Clock.fixed(groupTime.plusSeconds(51),ZoneOffset.UTC),true,true);var nextGroupClaim=laterGroup.claim().orElseThrow();
        assertFalse(laterGroup.complete(groupClaim));assertTrue(laterGroup.complete(nextGroupClaim));
        var charlie=new ChatIdentity(alice.issuer(),alice.tenantId(),"charlie");var membership=new JdbcGroupConversations(ds,directory,Clock.fixed(groupTime.plusSeconds(10),ZoneOffset.UTC),true);
        assertFalse(membership.leave(alice,group));assertTrue(membership.leave(charlie,group));assertTrue(new JdbcMessageAccess(ds,true).readVisiblePreview(charlie,group,"group-refresh").isEmpty());
        assertTrue(membership.addMember(alice,group,"charlie"));assertTrue(new JdbcMessageAccess(ds,true).readVisiblePreview(charlie,group,"group-refresh").isEmpty());
        assertFalse(membership.transferOwner(alice,group,"bob"));assertFalse(membership.transferOwner(charlie,group,"alice"));assertTrue(membership.transferOwner(alice,group,"charlie"));assertFalse(membership.removeMember(alice,group,"charlie"));assertTrue(membership.leave(alice,group));assertFalse(membership.leave(charlie,group));
        try(var c=ds.getConnection();var s=c.createStatement()){s.execute("DROP TABLE msgflow_core_refresh_outbox");}
        assertThrows(IllegalStateException.class,()->withEvents.send(alice,room,"rollback-event","不应提交"));
        try(var c=ds.getConnection();var s=c.prepareStatement("SELECT COUNT(*) FROM msgflow_core_message WHERE message_id=?")){s.setString(1,"rollback-event");try(var rows=s.executeQuery()){assertTrue(rows.next());assertEquals(0,rows.getInt(1));}}
    }
}
