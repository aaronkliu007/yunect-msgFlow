package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import com.mysql.cj.jdbc.MysqlDataSource;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="msgflow.mysql-direct-test",matches="true")
class MySqlDirectConversationsTest {
    @Test void samePairConcurrentlyCreatesOneConversationWithBothMembers() throws Exception {
        var url=System.getenv("MSGFLOW_TEST_MYSQL_URL");
        if(url==null||!url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/msgflow_test(?:\\?.*)?"))throw new IllegalArgumentException("Expected isolated local test database");
        var ds=new MysqlDataSource();ds.setURL(url);ds.setUser(System.getenv("MSGFLOW_TEST_MYSQL_USER"));ds.setPassword(System.getenv("MSGFLOW_TEST_MYSQL_PASSWORD"));
        try(var c=ds.getConnection()) {
            for(var path:java.util.List.of("/db/core/mysql/V1__message_read_model.sql","/db/core/mysql/V2__direct_conversation.sql"))
                try(var in=getClass().getResourceAsStream(path)){assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}
        }
        var chats=new JdbcDirectConversations(ds,(actor,target)->true,Clock.systemUTC());
        try(var pool=Executors.newFixedThreadPool(8)) {
            for(int round=0;round<10;round++) {
                var alice=new ChatIdentity("https://identity.test","tenant","alice"+round);var bob=new ChatIdentity("https://identity.test","tenant","bob"+round);
                var start=new java.util.concurrent.CountDownLatch(1);var tasks=new java.util.ArrayList<java.util.concurrent.Future<String>>();
                for(int n=0;n<8;n++){boolean first=n%2==0;tasks.add(pool.submit(()->{start.await();return chats.open(first?alice:bob,first?bob.subjectId():alice.subjectId()).orElseThrow();}));}
                start.countDown();var ids=new java.util.HashSet<String>();for(var task:tasks)ids.add(task.get());assertEquals(1,ids.size());
                String id=ids.iterator().next();assertTrue(new JdbcMessageWriter(ds,Clock.systemUTC()).send(alice,id,UUID.randomUUID().toString(),"hello").isPresent());
            }
        }
        try(var c=ds.getConnection();var s=c.createStatement()) {
            try(var rows=s.executeQuery("SELECT COUNT(*) FROM msgflow_core_direct")){rows.next();assertEquals(10,rows.getInt(1));}
            try(var rows=s.executeQuery("SELECT COUNT(*) FROM msgflow_core_membership")){rows.next();assertEquals(20,rows.getInt(1));}
        }
    }
}
