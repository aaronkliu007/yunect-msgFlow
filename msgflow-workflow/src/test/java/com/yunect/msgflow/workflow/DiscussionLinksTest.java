package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.DiscussionLinks;
import com.yunect.msgflow.workflow.api.WorkItemAuthorization;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DiscussionLinksTest {
    @Test void rechecksBothSystemsAndPersistsOnlySourceIdentifiers() throws Exception {
        var workflowDb = new JdbcDataSource();workflowDb.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=workflowDb.getConnection();var schema=getClass().getResourceAsStream("/db/workflow/V1__discussion_link.sql")) {
            assertNotNull(schema);RunScript.execute(c,new InputStreamReader(schema,StandardCharsets.UTF_8));
        }
        var allowedChat=new AtomicBoolean(true);var allowedItem=new AtomicBoolean(true);var allowedLink=new AtomicBoolean(true);
        var actor=new ChatIdentity("https://id.test","tenant-a","alice");
        var item=new DiscussionLinks.WorkItem("project",UUID.randomUUID());
        WorkItemAuthorization auth=new WorkItemAuthorization() {
            public boolean canRead(ChatIdentity a,DiscussionLinks.WorkItem i){return allowedItem.get();}
            public boolean canLink(ChatIdentity a,DiscussionLinks.WorkItem i){return allowedLink.get();}
        };
        var service=new DiscussionLinkService(new JdbcDiscussionLinkStore(workflowDb),
            (a,c,ids)->allowedChat.get()?java.util.Optional.of(ids.stream().map(id->"sensitive content").toList()):java.util.Optional.empty(),auth);
        var expected=new DiscussionLinks.Source("room",List.of("m1","m2"));
        assertTrue(service.link(actor,item,expected));
        assertTrue(service.link(actor,item,expected),"identical retries are idempotent");
        assertThrows(IllegalStateException.class,()->service.link(actor,item,new DiscussionLinks.Source("room",List.of("m2"))));
        assertEquals(expected,service.source(actor,item).orElseThrow());
        try(var c=workflowDb.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT * FROM msgflow_workflow_link")) {
            assertTrue(r.next());for(int i=1;i<=r.getMetaData().getColumnCount();i++) assertFalse(String.valueOf(r.getObject(i)).contains("sensitive content"));
        }
        allowedChat.set(false);assertTrue(service.source(actor,item).isEmpty());assertFalse(service.link(actor,item,expected));
        allowedChat.set(true);allowedItem.set(false);assertTrue(service.source(actor,item).isEmpty());
        allowedItem.set(true);allowedLink.set(false);assertFalse(service.link(actor,item,expected));
        assertTrue(service.source(new ChatIdentity(actor.issuer(),"tenant-b",actor.subjectId()),item).isEmpty());
        assertThrows(IllegalArgumentException.class,()->service.link(actor,item,new DiscussionLinks.Source("room",List.of("m1","m1"))));
        var unavailable=new DiscussionLinkService(new JdbcDiscussionLinkStore(workflowDb),(a,c,ids)->{fail("must authorize work item first");return java.util.Optional.empty();},new WorkItemAuthorization() {
            public boolean canRead(ChatIdentity a,DiscussionLinks.WorkItem i){throw new IllegalStateException("unavailable");}
            public boolean canLink(ChatIdentity a,DiscussionLinks.WorkItem i){return false;}
        });
        assertThrows(IllegalStateException.class,()->unavailable.source(actor,item));
    }
    @Test void concurrentIdenticalRequestsCreateOneLink() throws Exception {
        var db=new JdbcDataSource();db.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000");
        try(var c=db.getConnection();var schema=getClass().getResourceAsStream("/db/workflow/V1__discussion_link.sql")) {RunScript.execute(c,new InputStreamReader(schema,StandardCharsets.UTF_8));}
        var actor=new ChatIdentity("https://id.test","tenant-a","alice");var item=new DiscussionLinks.WorkItem("project",UUID.randomUUID());
        var source=new DiscussionLinks.Source("room",List.of("m1","m2"));var store=new JdbcDiscussionLinkStore(db);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var ready=new java.util.concurrent.CountDownLatch(1);
            var a=pool.submit(()->{ready.await();store.put(actor,item,source);return true;});
            var b=pool.submit(()->{ready.await();store.put(actor,item,source);return true;});
            ready.countDown();assertTrue(a.get());assertTrue(b.get());
        }
        assertEquals(source,store.find(actor,item).orElseThrow());
        try(var c=db.getConnection();var s=c.createStatement();var rows=s.executeQuery("SELECT COUNT(*) FROM msgflow_workflow_link")) {assertTrue(rows.next());assertEquals(1,rows.getInt(1));}
    }
}
