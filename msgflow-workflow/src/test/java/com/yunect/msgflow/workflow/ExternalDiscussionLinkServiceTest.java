package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.DiscussionLinks;
import com.yunect.msgflow.workflow.api.ExternalDiscussionLinks;
import com.yunect.msgflow.workflow.api.ExternalWorkItemAuthorization;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExternalDiscussionLinkServiceTest {
    @Test void independentlyIdentifiedWorkItemsPreserveBothProductsPermissionBoundaries() throws Exception {
        var db=new JdbcDataSource();db.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=db.getConnection();var stream=getClass().getResourceAsStream("/db/workflow/V4__external_discussion_link.sql")){assertNotNull(stream);RunScript.execute(c,new InputStreamReader(stream,StandardCharsets.UTF_8));}
        var workPermission=new AtomicBoolean(true);var chatPermission=new AtomicBoolean(true);
        ExternalWorkItemAuthorization authorization=new ExternalWorkItemAuthorization(){
            public boolean canRead(ChatIdentity actor,ExternalDiscussionLinks.WorkItem item){return workPermission.get();}
            public boolean canLink(ChatIdentity actor,ExternalDiscussionLinks.WorkItem item){return workPermission.get();}
        };
        var links=new ExternalDiscussionLinkService(new JdbcExternalDiscussionLinkStore(db),(actor,room,ids)->chatPermission.get()?Optional.of(ids.stream().map(x->"content").toList()):Optional.empty(),authorization);
        var actor=new ChatIdentity("https://msgflow.local","chat-tenant","alice");var id=UUID.randomUUID();
        var first=new ExternalDiscussionLinks.WorkItem("https://devflow.test","dev-tenant-a","project",id);
        var second=new ExternalDiscussionLinks.WorkItem("https://devflow.test","dev-tenant-b","project",id);
        var sourceA=new DiscussionLinks.Source("room-a",List.of("one","two"));var sourceB=new DiscussionLinks.Source("room-b",List.of("three"));
        assertTrue(links.link(actor,first,sourceA));assertTrue(links.link(actor,second,sourceB));assertTrue(links.link(actor,first,sourceA));
        assertEquals(sourceA,links.source(actor,first).orElseThrow());assertEquals(sourceB,links.source(actor,second).orElseThrow());
        var otherProduct=new ExternalDiscussionLinks.WorkItem("https://other-devflow.test","dev-tenant-a","project",id);
        assertTrue(links.source(actor,otherProduct).isEmpty());
        var otherChatTenant=new ChatIdentity(actor.issuer(),"different-chat-tenant","alice");assertTrue(links.source(otherChatTenant,first).isEmpty());
        assertThrows(com.yunect.msgflow.workflow.api.DiscussionLinkConflictException.class,()->links.link(actor,first,sourceB));
        workPermission.set(false);assertTrue(links.source(actor,first).isEmpty());assertFalse(links.link(actor,second,sourceB));
        workPermission.set(true);chatPermission.set(false);assertTrue(links.source(actor,first).isEmpty());assertFalse(links.link(actor,second,sourceB));
    }
}
