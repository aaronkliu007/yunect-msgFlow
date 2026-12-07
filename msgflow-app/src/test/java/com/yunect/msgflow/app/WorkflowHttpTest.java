package com.yunect.msgflow.app;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "msgflow.workflow-http-test", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.profiles.active=workflow-http-test", "yun.oidc.mode=resource-server", "yun.oidc.issuer=https://identity.example.test", "yun.oidc.audience=msgflow-api",
    "yun.oidc.jwk-set-uri=https://identity.example.test/oauth2/jwks", "msgflow.core.storage.enabled=true",
    "msgflow.modules.workflow.enabled=true", "msgflow.modules.workflow.links.enabled=true", "msgflow.modules.workflow.creation.enabled=true", "msgflow.identity.introspection-uri=https://identity.example.test/oauth2/introspect",
    "msgflow.identity.introspection-client-id=test-client", "msgflow.identity.introspection-client-secret=test-secret"})
@Import({IdentityHttpTest.TestJwks.class, WorkflowHttpTest.TestLinks.class})
class WorkflowHttpTest {
    @LocalServerPort int port;
    @Autowired DataSource dataSource;
    private final HttpClient client = HttpClient.newHttpClient();

    @Test void draftsPreserveSelectedSourcesAndRejectRevokedMembers() throws Exception {
        try (var c = dataSource.getConnection(); var s = c.createStatement()) {
            s.execute("INSERT INTO msgflow_core_membership VALUES ('https://identity.example.test','tenant','room','employee', TIMESTAMP '2020-01-01 00:00:00', FALSE, TRUE)");
            s.execute("INSERT INTO msgflow_core_message VALUES ('https://identity.example.test','tenant','room','m1', TIMESTAMP '2026-01-01 00:00:00', 'decision','employee')");
        }
        String token = IdentityHttpTest.jwt(true, "msgflow-api", "at+jwt", false);
        assertEquals(401, prepare(null, "{\"messageIds\":[\"m1\"]}").statusCode());
        assertEquals(404, prepare(IdentityHttpTest.jwtWithTenant("different-tenant"), "{\"messageIds\":[\"m1\"]}").statusCode());
        var draft = prepare(token, "{\"messageIds\":[\"m1\"]}");
        assertEquals(200, draft.statusCode()); assertTrue(draft.body().contains("decision")); assertTrue(draft.body().contains("m1"));
        assertEquals(404, prepare(token, "{\"messageIds\":[\"m1\",\"missing\"]}").statusCode());
        try (var c = dataSource.getConnection(); var s = c.createStatement()) { s.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE WHERE conversation_id='room'"); }
        var denied = prepare(token, "{\"messageIds\":[\"m1\"]}");
        assertEquals(404, denied.statusCode()); assertFalse(denied.body().contains("decision"));
    }
    @Test void linkedDiscussionRequiresBothCurrentPermissionsAndDoesNotCache() throws Exception {
        allowed.set(true);
        try (var c=dataSource.getConnection();var s=c.createStatement()) {
            s.execute("INSERT INTO msgflow_core_membership VALUES ('https://identity.example.test','tenant','linked-room','employee',TIMESTAMP '2020-01-01 00:00:00',FALSE,TRUE)");
            s.execute("INSERT INTO msgflow_core_message VALUES ('https://identity.example.test','tenant','linked-room','m-link',TIMESTAMP '2026-01-01 00:00:00','private decision','employee'), ('https://identity.example.test','tenant','linked-room','m-other',TIMESTAMP '2026-01-01 00:00:00','second','employee')");
        }
        String token=IdentityHttpTest.jwt(true,"msgflow-api","at+jwt",false);
        String path="/api/work-items/project/48ce90ea-6206-46a6-b00a-a2c7356a9046/discussion-source";
        String body="{\"conversationId\":\"linked-room\",\"messageIds\":[\"m-link\"]}";
        assertEquals(401,request("POST",path,null,body).statusCode());
        assertEquals(200,request("POST",path,token,body).statusCode());
        assertEquals(200,request("POST",path,token,body).statusCode());
        assertEquals(409,request("POST",path,token,"{\"conversationId\":\"linked-room\",\"messageIds\":[\"m-other\"]}").statusCode());
        var read=request("GET",path,token,null);assertEquals(200,read.statusCode());
        assertTrue(read.body().contains("m-link"));assertFalse(read.body().contains("private decision"));
        assertTrue(read.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        allowed.set(false);var denied=request("GET",path,token,null);assertEquals(404,denied.statusCode());
        assertTrue(denied.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        allowed.set(true);
        try(var c=dataSource.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE WHERE conversation_id='linked-room'");}
        assertEquals(404,request("GET",path,token,null).statusCode());
    }
    @Test void createdItemCanRecoverLinkWithoutCreatingAgain() throws Exception {
        allowed.set(false);created.set(0);
        try(var c=dataSource.getConnection();var s=c.createStatement()){
            s.execute("INSERT INTO msgflow_core_membership VALUES ('https://identity.example.test','tenant','creation-room','employee',TIMESTAMP '2020-01-01 00:00:00',FALSE,TRUE)");
            s.execute("INSERT INTO msgflow_core_message VALUES ('https://identity.example.test','tenant','creation-room','create-m1',TIMESTAMP '2026-01-01 00:00:00','decision','employee')");
        }
        var token=IdentityHttpTest.jwt(true,"msgflow-api","at+jwt",false);var id=java.util.UUID.randomUUID();String path="/api/discussion-work-items";
        String body="{\"operationId\":\""+id+"\",\"projectId\":\"project\",\"title\":\"跟进问题\",\"type\":\"TASK\",\"conversationId\":\"creation-room\",\"messageIds\":[\"create-m1\"]}";
        assertEquals(401,request("POST",path,null,body).statusCode());
        var first=request("POST",path,token,body);assertEquals(200,first.statusCode());assertTrue(first.body().contains("CREATED_PENDING"));assertEquals(1,created.get());
        var retryPath=path+"/"+id+"/retry-link";
        assertEquals(401,request("POST",retryPath,null,"{}").statusCode());
        assertEquals(404,request("POST",retryPath,IdentityHttpTest.jwtWithTenant("different-tenant"),"{}").statusCode());
        allowed.set(true);var retry=request("POST",retryPath,token,"{}");assertEquals(200,retry.statusCode());assertTrue(retry.body().contains("LINKED"));assertEquals(1,created.get());
        assertEquals(409,request("POST",path,token,body.replace("跟进问题","其他标题")).statusCode());
        var source=request("GET","/api/work-items/project/"+id+"/discussion-source",token,null);assertEquals(200,source.statusCode());assertTrue(source.body().contains("create-m1"));
        try(var c=dataSource.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE WHERE conversation_id='creation-room'");}
        assertEquals(404,request("POST",path,token,body).statusCode());assertEquals(404,request("POST",retryPath,token,"{}").statusCode());assertEquals(404,request("GET","/api/work-items/project/"+id+"/discussion-source",token,null).statusCode());
    }
    private static final java.util.concurrent.atomic.AtomicInteger created=new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicBoolean allowed=new java.util.concurrent.atomic.AtomicBoolean(true);
    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods=false)
    @org.springframework.context.annotation.Profile("workflow-http-test")
    static class TestLinks {
        @org.springframework.context.annotation.Bean(name="workflowDataSource") DataSource workflowDataSource() throws Exception {
            var db=new org.h2.jdbcx.JdbcDataSource();db.setURL("jdbc:h2:mem:"+java.util.UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
            try(var c=db.getConnection();var input=getClass().getResourceAsStream("/db/workflow/V1__discussion_link.sql")) {
                org.h2.tools.RunScript.execute(c,new java.io.InputStreamReader(input,java.nio.charset.StandardCharsets.UTF_8));
            }
            try(var c=db.getConnection();var input=getClass().getResourceAsStream("/db/workflow/V2__discussion_creation.sql")) {
                org.h2.tools.RunScript.execute(c,new java.io.InputStreamReader(input,java.nio.charset.StandardCharsets.UTF_8));
            }
            return db;
        }
        @org.springframework.context.annotation.Bean com.yunect.msgflow.workflow.api.WorkItemCreator creator(){return (actor,item,title,type)->created.incrementAndGet();}
        @org.springframework.context.annotation.Bean com.yunect.msgflow.workflow.api.WorkItemAuthorization workItemAuthorization() {
            return new com.yunect.msgflow.workflow.api.WorkItemAuthorization() {
                public boolean canRead(com.yunect.msgflow.core.api.ChatIdentity actor,com.yunect.msgflow.workflow.api.DiscussionLinks.WorkItem item){return allowed.get();}
                public boolean canLink(com.yunect.msgflow.core.api.ChatIdentity actor,com.yunect.msgflow.workflow.api.DiscussionLinks.WorkItem item){return allowed.get();}
            };
        }
    }
    private HttpResponse<String> request(String method,String path,String token,String body)throws Exception {
        var builder=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path));
        if(token!=null)builder.header("Authorization","Bearer "+token);
        if(body==null)builder.GET();else builder.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        return client.send(builder.build(),HttpResponse.BodyHandlers.ofString());
    }
    private HttpResponse<String> prepare(String token, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/conversations/room/work-item-drafts"))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) request.header("Authorization", "Bearer " + token);
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
