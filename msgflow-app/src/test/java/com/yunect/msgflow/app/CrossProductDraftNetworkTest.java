package com.yunect.msgflow.app;

import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.*;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import org.yunect.foundation.oidc.TrustedOidcTransport;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** 双端本机 HTTP；Identity、登录会话和受控环回传输均为测试替身。 */
@EnabledIfSystemProperty(named="msgflow.cross-product-http-test",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "spring.profiles.active=cross-product-http-test","yun.oidc.mode=resource-server","yun.oidc.issuer=https://identity.example.test","yun.oidc.audience=msgflow-api",
    "yun.oidc.jwk-set-uri=https://identity.example.test/oauth2/jwks","msgflow.core.storage.enabled=true","msgflow.modules.workflow.enabled=true",
    "msgflow.modules.workflow.links.enabled=true","msgflow.modules.workflow.handoff.enabled=true","msgflow.devflow.web-origin=https://devflow.example.test",
    "msgflow.identity.introspection-uri=https://identity.example.test/oauth2/introspect","msgflow.identity.introspection-client-id=test-client","msgflow.identity.introspection-client-secret=test-secret"})
@Import({IdentityHttpTest.TestJwks.class,CrossProductDraftNetworkTest.Fixture.class})
class CrossProductDraftNetworkTest {
    @LocalServerPort int port;
    @Autowired @Qualifier("dataSource") DataSource core;
    private final HttpClient http=HttpClient.newHttpClient();
    @Test void discussionBecomesWorkItemAndReturnsOnlyWhileBothPermissionsRemain() throws Exception {
        var fixture=metadata();assertNotNull(fixture.get("serverType"));assertEquals("embedded-servlet",fixture.get("serverType").asString());
        int devPort=fixture.get("port").asInt();assertTrue(devPort>0&&devPort<65536);var devOrigin=URI.create("http://127.0.0.1:"+devPort);
        String devToken=fixture.get("token").asString(),control=fixture.get("control").asString();
        String msgToken=IdentityHttpTest.jwtForClient("msgflow-api","desktop","session-a");
        try(var c=core.getConnection();var s=c.createStatement()){
            s.execute("INSERT INTO msgflow_core_membership VALUES ('https://identity.example.test','tenant','room','employee',TIMESTAMP '2020-01-01 00:00:00',TRUE,TRUE)");
            s.execute("INSERT INTO msgflow_core_membership VALUES ('https://identity.example.test','tenant','room','peer',TIMESTAMP '2020-01-01 00:00:00',TRUE,TRUE)");
        }
        assertEquals(401,msg("GET","/api/identity/me",null,null).statusCode());
        assertEquals(200,msg("GET","/api/identity/me",msgToken,null).statusCode());
        String message="{\"messageId\":\"m1\",\"content\":\"private source\"}";
        assertEquals(200,msg("POST","/api/conversations/room/messages",msgToken,message).statusCode());
        assertEquals(200,msg("POST","/api/conversations/room/messages",msgToken,message).statusCode());
        var written=msg("GET","/api/conversations/room/messages/m1",msgToken,null);
        assertEquals(200,written.statusCode());assertTrue(written.body().contains("private source"));
        var peer=msg("GET","/api/conversations/room/messages/m1",IdentityHttpTest.jwtForSubject("peer"),null);
        assertEquals(200,peer.statusCode());assertTrue(peer.body().contains("private source"));
        assertEquals(404,msg("GET","/api/conversations/room/messages/m1",IdentityHttpTest.jwtWithTenant("other"),null).statusCode());
        var draftId=UUID.randomUUID();String body="{\"draftId\":\""+draftId+"\",\"projectId\":\"project\",\"conversationId\":\"room\",\"messageIds\":[\"m1\"],\"text\":\"edited content\"}";
        var handoff=msg("POST","/api/discussion-draft-handoffs",msgToken,body);assertEquals(200,handoff.statusCode());assertFalse(handoff.body().contains("private source"));
        assertEquals(200,msg("GET","/api/discussion-draft-handoffs/"+draftId+"?projectId=project",msgToken,null).statusCode());
        var devPath="/api/v1/tenants/tenant/projects/project/discussion-drafts/"+draftId+"/confirm";
        var confirm=HttpRequest.newBuilder(devOrigin.resolve(devPath)).header("Authorization","Bearer "+devToken).header("Content-Type","application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"title\":\"Network test item\",\"type\":\"TASK\",\"description\":\"edited content\"}")).build();
        var created=http.send(confirm,HttpResponse.BodyHandlers.ofString());assertEquals(200,created.statusCode());
        var item=UUID.fromString(tools.jackson.databind.json.JsonMapper.shared().readTree(created.body()).get("workItemId").asString());
        var completed=msg("POST","/api/discussion-draft-handoffs/"+draftId+"/complete",msgToken,"{\"projectId\":\"project\"}");
        assertEquals(200,completed.statusCode());assertTrue(completed.body().contains(item.toString()));assertFalse(completed.body().contains("private source"));
        String source="/api/work-items/project/"+item+"/discussion-source";var found=msg("GET",source,msgToken,null);
        assertEquals(200,found.statusCode());assertTrue(found.body().contains("\"room\""));assertTrue(found.body().contains("\"m1\""));
        assertTrue(msg("GET","/api/conversations/room/messages/m1",msgToken,null).body().contains("private source"));
        try(var c=core.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE WHERE conversation_id='room'");}
        assertEquals(404,msg("GET",source,msgToken,null).statusCode());assertEquals(404,msg("GET","/api/conversations/room/messages/m1",msgToken,null).statusCode());
        try(var c=core.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_membership SET active=TRUE WHERE conversation_id='room'");}
        var revoke=HttpRequest.newBuilder(devOrigin.resolve("/api/v1/__fixture/revoke")).header("Authorization","Bearer "+devToken).header("X-Test-Control",control).POST(HttpRequest.BodyPublishers.noBody()).build();
        assertEquals(204,http.send(revoke,HttpResponse.BodyHandlers.discarding()).statusCode());assertEquals(404,msg("GET",source,msgToken,null).statusCode());
    }
    private HttpResponse<String> msg(String method,String path,String token,String body)throws Exception {
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path));if(token!=null)request.header("Authorization","Bearer "+token);
        if("GET".equals(method))request.GET();else request.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        return http.send(request.build(),HttpResponse.BodyHandlers.ofString());
    }
    private static tools.jackson.databind.JsonNode metadata() throws Exception {
        String dir=System.getenv("DEVFLOW_CROSS_TEST_DIR");if(dir==null)throw new IllegalStateException("Missing fixture directory");
        return tools.jackson.databind.json.JsonMapper.shared().readTree(Files.readString(Path.of(dir,"ready.json"),StandardCharsets.UTF_8));
    }
    @TestConfiguration(proxyBeanMethods=false) @Profile("cross-product-http-test") static class Fixture {
        @Bean(name="workflowDataSource") DataSource workflowDataSource()throws Exception {
            var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
            try(var c=ds.getConnection();var input=getClass().getResourceAsStream("/db/workflow/V1__discussion_link.sql")){
                assertNotNull(input);RunScript.execute(c,new java.io.InputStreamReader(input,StandardCharsets.UTF_8));}return ds;
        }
        @Bean DevFlowWorkItemAuthorization gateway()throws Exception {
            var data=metadata();int port=data.get("port").asInt();if(port<1||port>65535)throw new IllegalStateException("Invalid fixture port");
            var identityRest=new RestTemplate();var idServer=MockRestServiceServer.bindTo(identityRest).build();
            idServer.expect(manyTimes(),requestTo("https://identity.example.test/cross-jwks")).andRespond(withSuccess(data.get("jwks").asString(),MediaType.APPLICATION_JSON));
            idServer.expect(manyTimes(),requestTo("https://identity.example.test/cross-introspect")).andRespond(withSuccess("{\"active\":true,\"sub\":\"employee\"}",MediaType.APPLICATION_JSON));
            var identity=mock(TrustedOidcTransport.class);when(identity.restTemplate()).thenReturn(identityRest);
            var devflow=mock(TrustedOidcTransport.class);when(devflow.restTemplate()).thenReturn(new RestTemplate());String token=data.get("token").asString();
            return new DevFlowWorkItemAuthorization(URI.create("https://identity.example.test"),"devflow",URI.create("https://identity.example.test/cross-jwks"),
                URI.create("https://identity.example.test/cross-introspect"),"id","secret",identity,URI.create("http://127.0.0.1:"+port),devflow,()->token);
        }
    }
}
