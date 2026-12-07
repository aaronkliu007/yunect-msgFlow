package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.GroupConversations;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class JdbcGroupConversationsTest {
    @Test void ownerManagesMembersAndRejoinedMembersCannotReadOldMessages() throws Exception {
        var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=ds.getConnection()){for(String file:List.of("V1__message_read_model.sql","V7__group_conversation.sql"))try(var in=getClass().getResourceAsStream("/db/core/"+file)){assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}}
        var now=java.time.Instant.parse("2026-01-01T00:00:00Z");var initial=Clock.fixed(now,java.time.ZoneOffset.UTC);var later=Clock.fixed(now.plusSeconds(20),java.time.ZoneOffset.UTC);
        var first=new JdbcGroupConversations(ds,(actor,target)->!target.equals("disabled"),initial,false);var management=new JdbcGroupConversations(ds,(actor,target)->!target.equals("disabled"),later,false);
        var alice=new ChatIdentity("https://msgflow.local","tenant","alice");var bob=new ChatIdentity(alice.issuer(),"tenant","bob");var dave=new ChatIdentity(alice.issuer(),"tenant","dave");var outsider=new ChatIdentity(alice.issuer(),"tenant","outsider");String group=UUID.randomUUID().toString();
        first.create(alice,group,"群",List.of("bob","carol")).orElseThrow();var writer=new JdbcMessageWriter(ds,Clock.fixed(now.plusSeconds(10),java.time.ZoneOffset.UTC));var reader=new JdbcMessageAccess(ds);writer.send(alice,group,"old","之前的讨论").orElseThrow();
        assertTrue(management.members(outsider,group).isEmpty());assertFalse(management.addMember(bob,group,"dave"));assertFalse(management.removeMember(bob,group,"carol"));assertFalse(management.removeMember(alice,group,"alice"));assertFalse(management.addMember(alice,group,"disabled"));
        assertTrue(management.addMember(alice,group,"dave"));assertTrue(management.members(dave,group).orElseThrow().stream().anyMatch(m->m.subjectId().equals("alice")&&m.owner()));assertTrue(reader.readVisiblePreview(dave,group,"old").isEmpty());
        assertTrue(management.removeMember(alice,group,"bob"));assertTrue(reader.readVisiblePreview(bob,group,"old").isEmpty());assertTrue(management.addMember(alice,group,"bob"));assertTrue(reader.readVisiblePreview(bob,group,"old").isEmpty());
        new JdbcMessageWriter(ds,Clock.fixed(now.plusSeconds(30),java.time.ZoneOffset.UTC)).send(alice,group,"new","之后的讨论").orElseThrow();assertEquals("之后的讨论",reader.readVisiblePreview(bob,group,"new").orElseThrow());
    }
    @Test void createsOneGroupForThreeEmployeesAndRespectsMembership() throws Exception {
        var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=ds.getConnection()){for(String file:List.of("V1__message_read_model.sql","V7__group_conversation.sql"))try(var in=getClass().getResourceAsStream("/db/core/"+file)){assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}}
        var service=new JdbcGroupConversations(ds,(actor,target)->!target.equals("disabled"),Clock.systemUTC(),false);
        var alice=new ChatIdentity("https://msgflow.local","tenant","alice");var bob=new ChatIdentity(alice.issuer(),"tenant","bob");var carol=new ChatIdentity(alice.issuer(),"tenant","carol");var outsider=new ChatIdentity(alice.issuer(),"tenant","outsider");
        String id=UUID.randomUUID().toString();
        assertEquals(id,service.create(alice,id,"项目沟通",List.of("bob","carol")).orElseThrow());
        assertEquals(id,service.create(alice,id,"项目沟通",List.of("carol","bob")).orElseThrow());
        assertThrows(GroupConversations.Conflict.class,()->service.create(alice,id,"其他",List.of("bob","carol")));
        assertEquals("项目沟通",service.describe(bob,id).orElseThrow().name());assertTrue(service.describe(outsider,id).isEmpty());
        var writer=new JdbcMessageWriter(ds,Clock.systemUTC());var reader=new JdbcMessageAccess(ds);
        assertTrue(writer.send(bob,id,"one","同步进展").isPresent());assertEquals("同步进展",reader.readVisiblePreview(carol,id,"one").orElseThrow());assertTrue(reader.readVisiblePreview(outsider,id,"one").isEmpty());
        String invalid=UUID.randomUUID().toString();assertTrue(service.create(alice,invalid,"无效",List.of("bob","disabled")).isEmpty());
        assertTrue(service.describe(alice,invalid).isEmpty());
        try(var c=ds.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE WHERE subject_id='bob'");}
        assertTrue(service.describe(bob,id).isEmpty());assertTrue(reader.readVisiblePreview(bob,id,"one").isEmpty());
    }
}
