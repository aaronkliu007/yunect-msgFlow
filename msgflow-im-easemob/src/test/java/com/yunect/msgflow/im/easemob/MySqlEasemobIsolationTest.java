package com.yunect.msgflow.im.easemob;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.EmployeeDirectory;
import java.net.URI;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 只允许连接由测试脚本创建的本机临时库。 */
@EnabledIfSystemProperty(named="msgflow.mysql-im-test",matches="true")
class MySqlEasemobIsolationTest {
    @Test void mappingUsesOwnDatabaseAndConcurrentReservationsAreStable() throws Exception {
        String coreUrl=System.getenv("MSGFLOW_TEST_MYSQL_URL"),imUrl=System.getenv("MSGFLOW_TEST_IM_MYSQL_URL");
        if(coreUrl==null||!coreUrl.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/msgflow_test(?:\\?.*)?")||
            imUrl==null||!imUrl.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/msgflow_im_test(?:\\?.*)?"))throw new IllegalArgumentException("Expected isolated local test databases");
        var environment=new MockEnvironment().withProperty("msgflow.im.easemob.enabled","true").withProperty("msgflow.im.easemob.mapping.enabled","true")
            .withProperty("spring.datasource.url",coreUrl).withProperty("spring.datasource.username",System.getenv("MSGFLOW_TEST_MYSQL_USER"))
            .withProperty("spring.datasource.password",System.getenv("MSGFLOW_TEST_MYSQL_PASSWORD")).withProperty("msgflow.im.easemob.storage.url",imUrl)
            .withProperty("msgflow.im.easemob.storage.username",System.getenv("MSGFLOW_TEST_IM_MYSQL_USER"))
            .withProperty("msgflow.im.easemob.storage.password",System.getenv("MSGFLOW_TEST_IM_MYSQL_PASSWORD"));
        var configuration=new EasemobStorageAutoConfiguration();
        try(var core=configuration.coreDataSource(environment);var im=configuration.easemobDataSource(environment)){
        try(var c=core.getConnection();var statement=c.createStatement()){statement.execute("CREATE TABLE core_test_probe (id INT PRIMARY KEY)");}
        try(var c=im.getConnection();var s=c.createStatement()){
            try(var rows=s.executeQuery("SELECT count(*) FROM msgflow_easemob_account")){assertTrue(rows.next());assertEquals(0,rows.getInt(1));}
            assertThrows(SQLException.class,()->s.executeQuery("SELECT * FROM msgflow_test.core_test_probe"));
            assertThrows(SQLException.class,()->s.executeQuery("SELECT user FROM mysql.user"));
            assertThrows(SQLException.class,()->s.executeUpdate("DELETE FROM msgflow_easemob_account"));
            assertThrows(SQLException.class,()->s.execute("DROP TABLE msgflow_easemob_account"));
        }
        try(var c=core.getConnection();var s=c.createStatement()){
            assertThrows(SQLException.class,()->s.executeQuery("SELECT * FROM msgflow_im_test.msgflow_easemob_account"));
        }
        var identity=new ChatIdentity("https://id.test","tenant","alice");var other=new ChatIdentity("https://id.test","tenant","ALICE");
        var directory=mock(EmployeeDirectory.class);when(directory.active(any())).thenReturn(true);
        var mapping=new JdbcEasemobAccountMapping(im,directory,URI.create("https://example.test"),"org","app");
        var pool=Executors.newFixedThreadPool(6);var gate=new CountDownLatch(1);
        try {var tasks=new ArrayList<Future<String>>();for(int i=0;i<6;i++)tasks.add(pool.submit(()->{gate.await();return mapping.reserve(identity);}));
            gate.countDown();var names=new HashSet<String>();for(var task:tasks)names.add(task.get(10,TimeUnit.SECONDS));assertEquals(1,names.size());
            var username=names.iterator().next();var otherName=mapping.reserve(other);assertNotEquals(username,otherName);assertTrue(mapping.find(identity).isEmpty());
            mapping.confirmRegistered(identity,username);mapping.confirmRegistered(identity,username);assertEquals(Optional.of(username),mapping.find(identity));
            when(directory.active(identity)).thenReturn(false);assertTrue(mapping.find(identity).isEmpty());
            mapping.confirmRegistered(other,otherName);
            var http=new org.springframework.web.client.RestTemplate();var server=org.springframework.test.web.client.MockRestServiceServer.bindTo(http).build();
            var trusted=mock(org.yunect.foundation.oidc.TrustedOidcTransport.class);when(trusted.restTemplate()).thenReturn(http);
            server.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo("https://example.test/org/app/token"))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess("{\"access_token\":\"app-token\",\"expires_in\":3600}",org.springframework.http.MediaType.APPLICATION_JSON));
            server.expect(org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo("https://example.test/org/app/messages/users"))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess("{\"data\":{\""+otherName+"\":\"message-1\"}}",org.springframework.http.MediaType.APPLICATION_JSON));
            var tokens=new EasemobAppToken(URI.create("https://example.test"),"org","app","id","secret",trusted,java.time.Clock.systemUTC());
            var transport=new EasemobSignalTransport(URI.create("https://example.test"),"org","app","system",trusted,tokens,mapping::find);
            var queue=mock(com.yunect.msgflow.core.api.MessageRefreshQueue.class);var claim=new com.yunect.msgflow.core.api.MessageRefreshQueue.Claim(UUID.randomUUID().toString(),UUID.randomUUID().toString());
            when(queue.claim()).thenReturn(Optional.of(claim));when(queue.recipients(claim)).thenReturn(Optional.of(List.of(identity,other)));when(queue.complete(claim)).thenReturn(true);
            assertEquals(com.yunect.msgflow.im.RefreshDispatcher.Result.DELIVERED,new com.yunect.msgflow.im.RefreshDispatcher(queue,transport).deliverOne());
            verify(queue,never()).retry(any());server.verify();
        } finally {pool.shutdownNow();}
        }
    }
}
