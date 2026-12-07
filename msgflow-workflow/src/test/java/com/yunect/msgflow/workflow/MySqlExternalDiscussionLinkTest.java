package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.DiscussionLinks;
import com.yunect.msgflow.workflow.api.ExternalDiscussionLinks;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.h2.tools.RunScript;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="msgflow.mysql-external-link-test",matches="true")
class MySqlExternalDiscussionLinkTest {
    @Test void distinctProductTenantsPersistWithoutCrossProductTableAccess() throws Exception {
        String url=System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_URL");
        if(url==null||!url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/msgflow_workflow_test(?:\\?.*)?"))throw new IllegalStateException("Invalid test database");
        var ds=new DriverManagerDataSource(url,System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_USER"),System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_PASSWORD"));
        try(var c=ds.getConnection();var in=getClass().getResourceAsStream("/db/workflow/mysql/V4__external_discussion_link.sql")){assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}
        var store=new JdbcExternalDiscussionLinkStore(ds);var actor=new ChatIdentity("https://msgflow.local","chat","alice");var id=UUID.randomUUID();
        var a=new ExternalDiscussionLinks.WorkItem("https://devflow.test","dev-a","project",id);
        var b=new ExternalDiscussionLinks.WorkItem("https://devflow.test","dev-b","project",id);
        var first=new DiscussionLinks.Source("room-a",List.of("one","two"));var second=new DiscussionLinks.Source("room-b",List.of("three"));
        store.put(actor,a,first);store.put(actor,b,second);store.put(actor,a,first);
        assertEquals(first,store.find(actor,a).orElseThrow());assertEquals(second,store.find(actor,b).orElseThrow());
        assertThrows(com.yunect.msgflow.workflow.api.DiscussionLinkConflictException.class,()->store.put(actor,a,second));
        assertTrue(store.find(new ChatIdentity(actor.issuer(),"other","alice"),a).isEmpty());
        try(var c=ds.getConnection();var in=getClass().getResourceAsStream("/db/workflow/mysql/V6__external_object_discussion.sql")){assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}
        var objects=new JdbcExternalObjectDiscussionStore(ds);
        var requirement=new JdbcExternalObjectDiscussionStore.Target("https://devflow.test","dev-a","project","REQUIREMENT",id);
        var task=new JdbcExternalObjectDiscussionStore.Target("https://devflow.test","dev-a","project","TASK",id);
        var otherTenant=new JdbcExternalObjectDiscussionStore.Target("https://devflow.test","dev-b","project","REQUIREMENT",id);
        objects.put(actor,requirement,first);objects.put(actor,requirement,first);objects.put(actor,task,second);
        assertEquals(first,objects.find(actor,requirement).orElseThrow());assertEquals(second,objects.find(actor,task).orElseThrow());
        assertTrue(objects.find(actor,otherTenant).isEmpty());assertTrue(objects.find(new ChatIdentity(actor.issuer(),"other","alice"),requirement).isEmpty());
        assertThrows(com.yunect.msgflow.workflow.api.DiscussionLinkConflictException.class,()->objects.put(actor,requirement,second));
        assertThrows(java.sql.SQLException.class,()->java.sql.DriverManager.getConnection(System.getenv("MSGFLOW_TEST_MYSQL_URL"),System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_USER"),System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_PASSWORD")));
    }
}
