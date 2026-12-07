package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.*;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.*;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DiscussionWorkItemServiceTest {
    @Test void persistsCreatedStageAndRetriesOnlyTheLink() throws Exception {
        var db=database();var actor=new ChatIdentity("https://identity.test","tenant","alice");
        var id=UUID.randomUUID();var command=new DiscussionWorkItems.Command(id,"project","确认接口","TASK","room",List.of("m1","m2"));
        var visible=new AtomicBoolean(true);var createCalls=new AtomicInteger();var linkCalls=new AtomicInteger();var linkAllowed=new AtomicBoolean(false);
        DiscussionDrafts drafts=(a,c,ids)->{if(!visible.get())throw new SelectionUnavailableException();return new DiscussionDrafts.Draft(c,List.of(),"");};
        WorkItemCreator creator=(a,item,title,type)->{createCalls.incrementAndGet();assertEquals(id,item.workItemId());};
        DiscussionLinks links=new DiscussionLinks(){public boolean link(ChatIdentity a,WorkItem i,Source source){linkCalls.incrementAndGet();return linkAllowed.get();}public java.util.Optional<Source> source(ChatIdentity a,WorkItem i){return java.util.Optional.empty();}};
        var service=new DiscussionWorkItemService(new JdbcCreationStore(db),drafts,creator,links);
        assertEquals(DiscussionWorkItems.Stage.CREATED_PENDING,service.create(actor,command).stage());assertEquals(1,createCalls.get());
        var restarted=new DiscussionWorkItemService(new JdbcCreationStore(db),drafts,creator,links);
        linkAllowed.set(true);assertEquals(DiscussionWorkItems.Stage.LINKED,restarted.retryLink(actor,id).stage());assertEquals(1,createCalls.get());assertEquals(2,linkCalls.get());
        assertThrows(IllegalStateException.class,()->restarted.create(actor,new DiscussionWorkItems.Command(id,"project","不同标题","TASK","room",List.of("m1","m2"))));
        assertThrows(IllegalStateException.class,()->restarted.create(new ChatIdentity(actor.issuer(),actor.tenantId(),"other"),command));
        assertThrows(SelectionUnavailableException.class,()->restarted.retryLink(new ChatIdentity(actor.issuer(),actor.tenantId(),"other"),id));
        assertThrows(SelectionUnavailableException.class,()->restarted.retryLink(new ChatIdentity(actor.issuer(),"other",actor.subjectId()),id));
        assertThrows(SelectionUnavailableException.class,()->restarted.retryLink(new ChatIdentity("https://other.test",actor.tenantId(),actor.subjectId()),id));
        visible.set(false);assertThrows(SelectionUnavailableException.class,()->restarted.retryLink(actor,id));assertEquals(1,createCalls.get());
    }
    @Test void ambiguousRemoteFailureCanRetryWithTheSameWorkItemId() throws Exception {
        var db=database();var actor=new ChatIdentity("https://identity.test","tenant","alice");var id=UUID.randomUUID();
        var command=new DiscussionWorkItems.Command(id,"project","确认接口","TASK","room",List.of("m1"));var calls=new AtomicInteger();
        DiscussionDrafts drafts=(a,c,ids)->new DiscussionDrafts.Draft(c,List.of(),"");
        WorkItemCreator creator=(a,item,title,type)->{assertEquals(id,item.workItemId());if(calls.incrementAndGet()==1)throw new IllegalStateException("remote outcome unknown");};
        DiscussionLinks links=new DiscussionLinks(){public boolean link(ChatIdentity a,WorkItem i,Source source){return true;}public java.util.Optional<Source> source(ChatIdentity a,WorkItem i){return java.util.Optional.empty();}};
        var service=new DiscussionWorkItemService(new JdbcCreationStore(db),drafts,creator,links);
        assertThrows(IllegalStateException.class,()->service.create(actor,command));
        assertThrows(SelectionUnavailableException.class,()->service.retryLink(actor,id));assertEquals(1,calls.get());
        assertEquals(DiscussionWorkItems.Stage.LINKED,service.create(actor,command).stage());assertEquals(2,calls.get());
    }
    @Test void simultaneousIdenticalSubmissionsUseTheSameTargetAndRecoverableRecord() throws Exception {
        var db=database();var actor=new ChatIdentity("https://identity.test","tenant","alice");var id=UUID.randomUUID();
        var command=new DiscussionWorkItems.Command(id,"project","敏感的标题","TASK","room",List.of("m1","m2"));
        var targets=java.util.concurrent.ConcurrentHashMap.<UUID>newKeySet();var gate=new java.util.concurrent.CountDownLatch(2);
        DiscussionDrafts drafts=(a,c,ids)->new DiscussionDrafts.Draft(c,List.of(),"秘密消息正文");
        WorkItemCreator creator=(a,item,title,type)->{targets.add(item.workItemId());gate.countDown();try{if(!gate.await(5,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("timeout");}catch(InterruptedException error){Thread.currentThread().interrupt();throw new IllegalStateException(error);}};
        DiscussionLinks links=new DiscussionLinks(){public boolean link(ChatIdentity a,WorkItem i,Source source){assertEquals(new Source("room",List.of("m1","m2")),source);return true;}public java.util.Optional<Source> source(ChatIdentity a,WorkItem i){return java.util.Optional.empty();}};
        var service=new DiscussionWorkItemService(new JdbcCreationStore(db),drafts,creator,links);
        try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->service.create(actor,command));var b=pool.submit(()->service.create(actor,command));
            assertEquals(DiscussionWorkItems.Stage.LINKED,a.get().stage());assertEquals(DiscussionWorkItems.Stage.LINKED,b.get().stage());
        }
        assertEquals(java.util.Set.of(id),targets);
        try(var c=db.getConnection();var query=c.createStatement();var rows=query.executeQuery("SELECT * FROM msgflow_workflow_creation")){
            assertTrue(rows.next());for(int i=1;i<=rows.getMetaData().getColumnCount();i++){String value=String.valueOf(rows.getObject(i));assertFalse(value.contains("敏感的标题"));assertFalse(value.contains("秘密消息正文"));}assertFalse(rows.next());
        }
    }
    @Test void rejectsMalformedInputBeforeCallingEitherSystem() throws Exception {
        var calls=new AtomicInteger();DiscussionDrafts drafts=(a,c,ids)->{calls.incrementAndGet();return new DiscussionDrafts.Draft(c,List.of(),"");};
        WorkItemCreator creator=(a,item,title,type)->fail("must not create");
        DiscussionLinks links=new DiscussionLinks(){public boolean link(ChatIdentity a,WorkItem i,Source source){fail("must not link");return false;}public java.util.Optional<Source> source(ChatIdentity a,WorkItem i){return java.util.Optional.empty();}};
        var service=new DiscussionWorkItemService(new JdbcCreationStore(database()),drafts,creator,links);var actor=new ChatIdentity("https://identity.test","tenant","alice");
        assertThrows(IllegalArgumentException.class,()->service.create(actor,new DiscussionWorkItems.Command(UUID.randomUUID(),"a\\b","title","TASK","room",List.of("m1"))));
        assertThrows(IllegalArgumentException.class,()->service.create(actor,new DiscussionWorkItems.Command(UUID.randomUUID(),"project","title",null,"room",List.of("m1"))));
        assertThrows(IllegalArgumentException.class,()->service.create(actor,new DiscussionWorkItems.Command(UUID.randomUUID(),"project","title","TASK","room",List.of("m1","m1"))));
        assertEquals(0,calls.get());
    }
    private JdbcDataSource database() throws Exception {
        var db=new JdbcDataSource();db.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=db.getConnection();var schema=getClass().getResourceAsStream("/db/workflow/V2__discussion_creation.sql")){assertNotNull(schema);RunScript.execute(c,new InputStreamReader(schema,StandardCharsets.UTF_8));}return db;
    }
}
