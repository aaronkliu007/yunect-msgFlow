package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.DiscussionLinks;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.h2.tools.RunScript;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="msgflow.mysql-card-test",matches="true")
class MySqlWorkItemCardStoreTest {
    @Test void isolatedMySqlStoreReservesOnceUnderConcurrency() throws Exception {
        String url=System.getenv("MSGFLOW_TEST_MYSQL_URL");
        if(url==null||!url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/msgflow_test(?:\\?.*)?"))throw new IllegalArgumentException("Expected isolated local test database");
        var ds=new DriverManagerDataSource(url,System.getenv("MSGFLOW_TEST_MYSQL_USER"),System.getenv("MSGFLOW_TEST_MYSQL_PASSWORD"));
        try(var c=ds.getConnection();var in=getClass().getResourceAsStream("/db/workflow/mysql/V3__work_item_card.sql")) {
            assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));
        }
        var store=new JdbcWorkItemCardStore(ds);var alice=new ChatIdentity("https://identity.test","tenant","alice");
        var item=new DiscussionLinks.WorkItem("project",UUID.randomUUID());var start=new java.util.concurrent.CountDownLatch(1);
        try(var executor=java.util.concurrent.Executors.newFixedThreadPool(8)) {
            var futures=new java.util.ArrayList<java.util.concurrent.Future<JdbcWorkItemCardStore.Row>>();
            for(int n=0;n<8;n++)futures.add(executor.submit(()->{start.await();return store.reserve(alice,item,"room");}));
            start.countDown();var ids=new java.util.HashSet<String>();for(var f:futures)ids.add(f.get().messageId());assertEquals(1,ids.size());
        }
        var row=store.findItem(alice,item).orElseThrow();assertFalse(row.published());store.markPublished(alice,row);
        assertTrue(store.findMessage(alice,"room",row.messageId()).orElseThrow().published());
        assertTrue(store.findMessage(new ChatIdentity(alice.issuer(),"other","alice"),"room",row.messageId()).isEmpty());
    }
}
