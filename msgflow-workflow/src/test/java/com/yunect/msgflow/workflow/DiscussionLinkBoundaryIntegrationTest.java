package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.JdbcMessageAccess;
import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.DiscussionLinks;
import com.yunect.msgflow.workflow.api.WorkItemAuthorization;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DiscussionLinkBoundaryIntegrationTest {
    @Test void separateDatabasesAndCurrentPermissionsProtectOriginalDiscussion() throws Exception {
        var core=db();var workflow=db();
        schema(core,"/db/core/V1__message_read_model.sql");schema(workflow,"/db/workflow/V1__discussion_link.sql");
        try(var c=core.getConnection();var s=c.createStatement()) {
            s.execute("INSERT INTO msgflow_core_membership VALUES ('https://id.test','t','room','alice',TIMESTAMP '2026-01-01 00:00:00',FALSE,TRUE),('https://id.test','t','room','bob',TIMESTAMP '2026-01-01 00:00:00',FALSE,TRUE)");
            s.execute("INSERT INTO msgflow_core_message VALUES ('https://id.test','t','room','m1',TIMESTAMP '2026-01-01 00:00:00','private discussion','alice')");
            assertThrows(SQLException.class,()->s.executeQuery("SELECT * FROM msgflow_workflow_link"));
        }
        try(var c=workflow.getConnection();var s=c.createStatement()) {assertThrows(SQLException.class,()->s.executeQuery("SELECT * FROM msgflow_core_message"));}
        var itemPermission=new AtomicBoolean(true);
        var authorization=new WorkItemAuthorization(){
            public boolean canRead(ChatIdentity actor,DiscussionLinks.WorkItem item){return itemPermission.get();}
            public boolean canLink(ChatIdentity actor,DiscussionLinks.WorkItem item){return itemPermission.get();}
        };
        var links=new DiscussionLinkService(new JdbcDiscussionLinkStore(workflow),new JdbcMessageAccess(core),authorization);
        var alice=new ChatIdentity("https://id.test","t","alice");var bob=new ChatIdentity("https://id.test","t","bob");
        var workItem=new DiscussionLinks.WorkItem("project",UUID.randomUUID());var source=new DiscussionLinks.Source("room",List.of("m1"));
        assertTrue(links.link(alice,workItem,source));assertEquals(source,links.source(bob,workItem).orElseThrow());
        try(var c=core.getConnection();var s=c.createStatement()) {s.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE WHERE subject_id='bob'");}
        assertTrue(links.source(bob,workItem).isEmpty());assertEquals(source,links.source(alice,workItem).orElseThrow());
        itemPermission.set(false);assertTrue(links.source(alice,workItem).isEmpty());
    }
    private JdbcDataSource db(){var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");return ds;}
    private void schema(JdbcDataSource db,String path)throws Exception{try(var c=db.getConnection();var s=getClass().getResourceAsStream(path)){assertNotNull(s);RunScript.execute(c,new InputStreamReader(s,StandardCharsets.UTF_8));}}
}
