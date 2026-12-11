package com.yunect.msgflow.app;

import java.io.InputStreamReader;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.yunect.foundation.security.Pbkdf2PasswordHasher;
import static org.junit.jupiter.api.Assertions.*;

/** 产品自有账号、真实 HTTP 和两个独立的内存数据库；不依赖 Identity。 */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "yun.oidc.mode=off","server.servlet.session.cookie.secure=false","server.forward-headers-strategy=framework",
    "msgflow.accounts.enabled=true","msgflow.accounts.tenant-id=tenant","msgflow.core.storage.enabled=true",
    "msgflow.core.directory.enabled=true","msgflow.core.direct.enabled=true","msgflow.core.group.enabled=true","msgflow.directory.administrators=tenant:alice"})
@org.springframework.test.context.ActiveProfiles("local-chat-test")
@Import(LocalChatNetworkTest.Storage.class)
class LocalChatNetworkTest {
    @LocalServerPort int port;
    @Autowired @Qualifier("accountDataSource") DataSource accounts;
    @Autowired @Qualifier("dataSource") DataSource core;

    @Test void twoLocalAccountsExchangeMessagesAndMembershipIsEnforced() throws Exception {
        if(System.getenv("MSGFLOW_LOCAL_TEST_CORE_URL")!=null) {
            assertThrows(java.sql.SQLException.class,()->java.sql.DriverManager.getConnection(System.getenv("MSGFLOW_LOCAL_TEST_ACCOUNT_URL"),System.getenv("MSGFLOW_LOCAL_TEST_CORE_USER"),System.getenv("MSGFLOW_LOCAL_TEST_CORE_PASSWORD")));
            assertThrows(java.sql.SQLException.class,()->java.sql.DriverManager.getConnection(System.getenv("MSGFLOW_LOCAL_TEST_CORE_URL"),System.getenv("MSGFLOW_LOCAL_TEST_ACCOUNT_USER"),System.getenv("MSGFLOW_LOCAL_TEST_ACCOUNT_PASSWORD")));
        }
        String hash=new Pbkdf2PasswordHasher().hash("test-password-123".toCharArray());
        try(var c=accounts.getConnection();var s=c.prepareStatement("INSERT INTO msgflow_identity_account VALUES ('tenant',?,?,?,TRUE,0)")) {
            for(String user:new String[]{"alice"}) {s.setString(1,user);s.setString(2,user);s.setString(3,hash);s.executeUpdate();}
        }
        try(var c=accounts.getConnection();var s=c.createStatement()) {s.execute("INSERT INTO msgflow_identity_account_administrator VALUES ('https://msgflow.local','tenant','alice',TRUE)");}
        var alice=new Browser();var bob=new Browser();var stranger=new Browser();
        assertEquals(401,stranger.get("/api/conversations").statusCode());
        assertEquals(204,alice.login("alice").statusCode());
        assertEquals(403,alice.get("/api/accounts/capability").statusCode());
        assertTrue(alice.secureGet("/api/accounts/capability").body().contains("true"));
        assertEquals(404,alice.secureGet("/api/accounts/by-subject?subjectId=bob").statusCode());
        assertEquals(204,alice.securePost("/api/accounts","{\"loginName\":\"bob\",\"subjectId\":\"bob\",\"password\":\"test-password-123\"}").statusCode());
        var account=alice.secureGet("/api/accounts/by-subject?subjectId=bob");assertTrue(account.body().contains("bob"));assertFalse(account.body().contains("test-password"));
        assertEquals(409,alice.securePost("/api/accounts","{\"loginName\":\"bob\",\"subjectId\":\"bob\",\"password\":\"test-password-123\"}").statusCode());
        assertEquals(204,bob.login("bob").statusCode());
        assertEquals(403,bob.secureGet("/api/accounts/by-subject?subjectId=alice").statusCode());
        assertEquals(200,alice.put("/api/directory/employees","{\"subjectId\":\"alice\",\"displayName\":\"Alice\",\"organization\":\"Team\",\"enabled\":true,\"version\":0}").statusCode());
        assertEquals(200,alice.put("/api/directory/employees","{\"subjectId\":\"bob\",\"displayName\":\"Bob\",\"organization\":\"Team\",\"enabled\":true,\"version\":0}").statusCode());
        assertEquals(200,alice.put("/api/directory/employees","{\"subjectId\":\"carol\",\"displayName\":\"Carol\",\"organization\":\"Team\",\"enabled\":true,\"version\":0}").statusCode());
        assertEquals(204,alice.securePost("/api/accounts","{\"loginName\":\"carol\",\"subjectId\":\"carol\",\"password\":\"test-password-123\"}").statusCode());
        var carol=new Browser();assertEquals(204,carol.login("carol").statusCode());
        String groupId=UUID.randomUUID().toString();String groupBody="{\"operationId\":\""+groupId+"\",\"name\":\"项目沟通\",\"memberIds\":[\"bob\",\"carol\"]}";
        assertEquals(200,alice.post("/api/group-conversations",groupBody).statusCode());
        assertEquals(200,alice.post("/api/group-conversations",groupBody).statusCode());
        assertEquals(200,bob.get("/api/group-conversations/"+groupId).statusCode());
        assertTrue(bob.get("/api/conversations").body().contains(groupId));
        assertEquals(200,alice.post("/api/conversations/"+groupId+"/messages","{\"messageId\":\"group-msg\",\"content\":\"群消息\"}").statusCode());
        assertTrue(bob.get("/api/conversations/"+groupId+"/messages/group-msg").body().contains("群消息"));
        assertTrue(carol.get("/api/conversations/"+groupId+"/messages/group-msg").body().contains("群消息"));
        assertEquals(200,carol.post("/api/conversations/"+groupId+"/messages","{\"messageId\":\"group-reply\",\"content\":\"收到\"}").statusCode());
        assertTrue(bob.get("/api/conversations/"+groupId+"/messages/group-reply").body().contains("收到"));
        assertTrue(alice.get("/api/contacts?keyword=Bob").body().contains("bob"));
        var opened=alice.post("/api/direct-conversations","{\"targetSubjectId\":\"bob\"}");assertEquals(200,opened.statusCode());
        String room=tools.jackson.databind.json.JsonMapper.shared().readTree(opened.body()).get("conversationId").asString();
        assertTrue(bob.get("/api/conversations").body().contains(room));
        assertEquals(200,alice.post("/api/conversations/"+room+"/messages","{\"messageId\":\"one\",\"content\":\"hello bob\"}").statusCode());
        assertTrue(bob.get("/api/conversations/"+room+"/messages/one").body().contains("hello bob"));
        assertEquals(200,bob.post("/api/conversations/"+room+"/messages","{\"messageId\":\"two\",\"content\":\"hello alice\"}").statusCode());
        assertTrue(alice.get("/api/conversations/"+room+"/messages/two").body().contains("hello alice"));
        try(var c=core.getConnection();var s=c.createStatement()) {s.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE WHERE subject_id='bob'");}
        assertEquals(404,bob.get("/api/group-conversations/"+groupId).statusCode());
        assertEquals(404,bob.get("/api/conversations/"+groupId+"/messages/group-msg").statusCode());
        assertEquals(404,bob.get("/api/conversations/"+room+"/messages/one").statusCode());
        assertEquals(404,bob.post("/api/conversations/"+room+"/messages","{\"messageId\":\"three\",\"content\":\"blocked\"}").statusCode());
        assertEquals(200,alice.get("/api/conversations/"+room+"/messages/two").statusCode());
        assertEquals(204,alice.securePut("/api/accounts/password","{\"loginName\":\"bob\",\"version\":0,\"password\":\"replacement-pass-123\"}").statusCode());
        assertEquals(401,bob.get("/api/conversations").statusCode());
        assertEquals(401,bob.login("bob").statusCode());
        assertEquals(204,bob.loginWithPassword("bob","replacement-pass-123").statusCode());
        assertEquals(204,alice.securePut("/api/accounts/status","{\"loginName\":\"bob\",\"version\":1,\"enabled\":false}").statusCode());
        assertEquals(401,bob.get("/api/conversations").statusCode());
        assertEquals(409,alice.securePut("/api/accounts/status","{\"loginName\":\"alice\",\"version\":0,\"enabled\":false}").statusCode());
    }
    final class Browser {
        final CookieManager cookies=new CookieManager(null,CookiePolicy.ACCEPT_ALL);
        final HttpClient client=HttpClient.newBuilder().cookieHandler(cookies).build();
        URI uri(String path){return URI.create("http://127.0.0.1:"+port+path);}
        HttpResponse<String> get(String path) throws Exception {return client.send(HttpRequest.newBuilder(uri(path)).GET().build(),HttpResponse.BodyHandlers.ofString());}
        HttpResponse<String> post(String path,String body) throws Exception {
            String csrf=cookies.getCookieStore().getCookies().stream().filter(c->c.getName().equals("XSRF-TOKEN")).findFirst().orElseThrow().getValue();
            return client.send(HttpRequest.newBuilder(uri(path)).header("Content-Type","application/json").header("X-CSRF-TOKEN",csrf).POST(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
        }
        HttpResponse<String> put(String path,String body) throws Exception {
            String csrf=cookies.getCookieStore().getCookies().stream().filter(c->c.getName().equals("XSRF-TOKEN")).findFirst().orElseThrow().getValue();
            return client.send(HttpRequest.newBuilder(uri(path)).header("Content-Type","application/json").header("X-CSRF-TOKEN",csrf).PUT(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
        }
        HttpResponse<String> secureGet(String path) throws Exception {return client.send(HttpRequest.newBuilder(uri(path)).header("X-Forwarded-Proto","https").GET().build(),HttpResponse.BodyHandlers.ofString());}
        HttpResponse<String> securePost(String path,String body) throws Exception {
            String csrf=cookies.getCookieStore().getCookies().stream().filter(c->c.getName().equals("XSRF-TOKEN")).findFirst().orElseThrow().getValue();
            return client.send(HttpRequest.newBuilder(uri(path)).header("X-Forwarded-Proto","https").header("Content-Type","application/json").header("X-CSRF-TOKEN",csrf).POST(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
        }
        HttpResponse<String> securePut(String path,String body) throws Exception {
            String csrf=cookies.getCookieStore().getCookies().stream().filter(c->c.getName().equals("XSRF-TOKEN")).findFirst().orElseThrow().getValue();
            return client.send(HttpRequest.newBuilder(uri(path)).header("X-Forwarded-Proto","https").header("Content-Type","application/json").header("X-CSRF-TOKEN",csrf).PUT(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
        }
        HttpResponse<String> login(String username) throws Exception {return loginWithPassword(username,"test-password-123");}
        HttpResponse<String> loginWithPassword(String username,String password) throws Exception {assertEquals(204,get("/api/csrf").statusCode());return post("/api/local-login","{\"username\":\""+username+"\",\"password\":\""+password+"\"}");}
    }
    @TestConfiguration(proxyBeanMethods=false)
    @org.springframework.context.annotation.Profile("local-chat-test")
    static class Storage {
        @Bean(name="dataSource") DataSource core() throws Exception {return source("CORE", "core", "V1__message_read_model.sql","V2__direct_conversation.sql","V3__employee_directory.sql","V4__directory_roles.sql","V5__directory_audit.sql","V7__group_conversation.sql","V8__message_read_state.sql","V9__message_order.sql","V10__message_reply.sql","V11__message_mentions.sql");}
        @Bean(name="accountDataSource") DataSource accounts() throws Exception {return source("ACCOUNT", "identity", "V1__account.sql","V2__account_audit.sql","V3__account_administrator.sql","V4__bootstrap.sql");}
        private DataSource source(String kind,String module,String... migrations) throws Exception {
            String coreUrl=System.getenv("MSGFLOW_LOCAL_TEST_CORE_URL"), accountUrl=System.getenv("MSGFLOW_LOCAL_TEST_ACCOUNT_URL");
            if ((coreUrl==null||coreUrl.isBlank()) != (accountUrl==null||accountUrl.isBlank())) throw new IllegalStateException("Both isolated test databases must be configured together");
            String url=System.getenv("MSGFLOW_LOCAL_TEST_"+kind+"_URL"); DataSource ds; String base;
            if(url==null||url.isBlank()) {
                var h2=new JdbcDataSource();h2.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");ds=h2;base="/db/"+module+"/";
            } else {
                String expected=kind.equals("CORE")?"msgflow_test":"msgflow_account_test";
                if(!url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/"+expected+"(?:\\?.*)?"))throw new IllegalArgumentException("Unexpected test database");
                var mysql=new org.springframework.jdbc.datasource.DriverManagerDataSource();mysql.setUrl(url);
                mysql.setUsername(System.getenv("MSGFLOW_LOCAL_TEST_"+kind+"_USER"));mysql.setPassword(System.getenv("MSGFLOW_LOCAL_TEST_"+kind+"_PASSWORD"));ds=mysql;base="/db/"+module+"/mysql/";
            }
            try(var connection=ds.getConnection()) {for(String name:migrations)try(var in=getClass().getResourceAsStream(base+name)){assertNotNull(in);RunScript.execute(connection,new InputStreamReader(in,StandardCharsets.UTF_8));}}
            return ds;
        }
    }
}
