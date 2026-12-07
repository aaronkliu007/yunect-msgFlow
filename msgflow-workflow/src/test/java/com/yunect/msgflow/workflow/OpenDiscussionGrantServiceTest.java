package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.DiscussionLinks;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import org.yunect.foundation.security.Pbkdf2PasswordHasher;
import static org.junit.jupiter.api.Assertions.*;

class OpenDiscussionGrantServiceTest {
    @Test void authorizesAllTwentyLongMessagesWithoutLosingTheOriginalSource() throws Exception {
        var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=ds.getConnection()){for(String name:List.of("V4__external_discussion_link.sql","V5__discussion_grant.sql"))try(var in=getClass().getResourceAsStream("/db/workflow/"+name)){RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}}
        var allowed=new AtomicBoolean(true);var ids=java.util.stream.IntStream.range(0,20).mapToObj(i->"m"+i).toList();
        var service=new OpenDiscussionGrantService(new JdbcOpenDiscussionGrantStore(ds),new JdbcExternalDiscussionLinkStore(ds),new Pbkdf2PasswordHasher(),
            (actor,room,selected)->allowed.get()?Optional.of(selected.stream().map(id->"字".repeat(1000)).toList()):Optional.empty(),actor->true,Clock.systemUTC());
        var source=new DiscussionLinks.Source("room",ids);var id=UUID.randomUUID();String token="grant1-"+UUID.randomUUID();
        assertTrue(service.create(new ChatIdentity("https://msgflow.local","team","alice"),id,token,"devflow",source,"已整理"));
        var draft=service.read("devflow","team",id,token).orElseThrow();assertEquals(ids,draft.source().messageIds());assertEquals(20,draft.previews().size());
        allowed.set(false);assertTrue(service.read("devflow","team",id,token).isEmpty());
    }
    @Test void publishedWorkItemLinkSurvivesLostResponseAndRequiresCurrentAccess() throws Exception {
        var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=ds.getConnection()){for(String name:List.of("V4__external_discussion_link.sql","V5__discussion_grant.sql"))try(var in=getClass().getResourceAsStream("/db/workflow/"+name)){RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}}
        var allowed=new AtomicBoolean(true);var lost=new AtomicBoolean(true);var sent=new java.util.concurrent.ConcurrentHashMap<String,String>();var count=new java.util.concurrent.atomic.AtomicInteger();
        com.yunect.msgflow.core.api.MessageWriter writer=(actor,room,id,content)->{count.incrementAndGet();sent.putIfAbsent(id,content);if(lost.getAndSet(false))throw new IllegalStateException("response lost");return Optional.of(new com.yunect.msgflow.core.api.MessageWriter.Receipt(id,Instant.parse("2026-12-02T10:00:00Z")));};
        com.yunect.msgflow.core.api.MessageAccess access=(actor,room,id)->Optional.ofNullable(sent.get(id));
        var service=new OpenDiscussionGrantService(new JdbcOpenDiscussionGrantStore(ds),new JdbcExternalDiscussionLinkStore(ds),new Pbkdf2PasswordHasher(),(a,c,ids)->allowed.get()?Optional.of(List.of("original")):Optional.empty(),a->true,Clock.fixed(Instant.parse("2026-12-02T10:00:00Z"),ZoneOffset.UTC),writer,access);
        var actor=new ChatIdentity("https://msgflow.local","chat-tenant","alice");var source=new DiscussionLinks.Source("room",List.of("m1"));var id=UUID.fromString("11111111-1111-4111-8111-111111111111");String token="grant1-22222222-2222-4222-8222-222222222222";
        var item=new com.yunect.msgflow.workflow.api.ExternalDiscussionLinks.WorkItem("https://devflow.example","dev-tenant","project",UUID.randomUUID());
        assertTrue(service.create(actor,id,token,"devflow",source,"draft"));assertFalse(service.publish("devflow","chat-tenant",id,token,item));assertEquals(0,count.get());
        assertTrue(service.complete("devflow","chat-tenant",id,token,item));assertThrows(IllegalStateException.class,()->service.publish("devflow","chat-tenant",id,token,item));
        assertTrue(service.publish("devflow","chat-tenant",id,token,item));assertTrue(service.publish("devflow","chat-tenant",id,token,item));assertEquals(1,count.get());assertEquals(1,sent.size());
        String content=sent.values().iterator().next();assertTrue(content.startsWith("https://devflow.example/#/work-item?"));assertFalse(content.contains(token));assertFalse(content.contains("original"));
        allowed.set(false);assertFalse(service.publish("devflow","chat-tenant",id,token,item));assertEquals(1,count.get());
    }
    @Test void productReadsOnlyExplicitlySharedCurrentDiscussion() throws Exception {
        var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=ds.getConnection()){for(String name:List.of("V4__external_discussion_link.sql","V5__discussion_grant.sql"))try(var in=getClass().getResourceAsStream("/db/workflow/"+name)){assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}}
        var allowed=new AtomicBoolean(true);var employee=new AtomicBoolean(true);var time=Instant.parse("2026-12-02T10:00:00Z");
        var service=new OpenDiscussionGrantService(new JdbcOpenDiscussionGrantStore(ds),new JdbcExternalDiscussionLinkStore(ds),new Pbkdf2PasswordHasher(),
            (actor,room,ids)->allowed.get()?Optional.of(ids.stream().map(id->"message-"+id).toList()):Optional.empty(),actor->employee.get(),Clock.fixed(time,ZoneOffset.UTC));
        var alice=new ChatIdentity("https://msgflow.local","chat-tenant","alice");var source=new DiscussionLinks.Source("room",List.of("m1","m2"));
        var id=UUID.fromString("11111111-1111-4111-8111-111111111111");String token="grant1-22222222-2222-4222-8222-222222222222";
        assertTrue(service.create(alice,id,token,"devflow",source,"请跟进"));assertTrue(service.create(alice,id,token,"devflow",source,"请跟进"));
        var result=service.read("devflow","chat-tenant",id,token).orElseThrow();assertEquals("请跟进",result.editableText());assertEquals(source,result.source());
        var item=new com.yunect.msgflow.workflow.api.ExternalDiscussionLinks.WorkItem("https://devflow.example","dev-tenant","project",UUID.randomUUID());
        assertTrue(service.complete("devflow","chat-tenant",id,token,item));
        assertEquals(source,service.source("chat-tenant",item).orElseThrow());
        assertFalse(service.complete("other","chat-tenant",id,token,item));
        assertTrue(service.source("other-chat-tenant",item).isEmpty());
        assertTrue(service.read("other","chat-tenant",id,token).isEmpty());assertTrue(service.read("devflow","other",id,token).isEmpty());
        assertTrue(service.read("devflow","chat-tenant",id,"grant1-33333333-3333-4333-8333-333333333333").isEmpty());
        assertThrows(com.yunect.msgflow.workflow.api.DiscussionCreationConflictException.class,()->service.create(alice,id,token,"devflow",new DiscussionLinks.Source("room",List.of("other")),"请跟进"));
        allowed.set(false);assertTrue(service.read("devflow","chat-tenant",id,token).isEmpty());allowed.set(true);employee.set(false);
        assertTrue(service.read("devflow","chat-tenant",id,token).isEmpty());
        var expired=new OpenDiscussionGrantService(new JdbcOpenDiscussionGrantStore(ds),new JdbcExternalDiscussionLinkStore(ds),new Pbkdf2PasswordHasher(),(a,c,ids)->Optional.of(List.of("a","b")),a->true,Clock.fixed(time.plusSeconds(901),ZoneOffset.UTC));
        assertTrue(expired.read("devflow","chat-tenant",id,token).isEmpty());
        try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT token_hash FROM msgflow_workflow_discussion_grant")){assertTrue(r.next());assertFalse(r.getString(1).contains(token));}
    }
}
