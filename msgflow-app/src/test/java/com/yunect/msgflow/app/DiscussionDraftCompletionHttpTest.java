package com.yunect.msgflow.app;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.*;
import java.net.URI;
import java.net.http.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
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
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

@EnabledIfSystemProperty(named="msgflow.draft-completion-http-test",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "spring.profiles.active=draft-completion-http-test","yun.oidc.mode=resource-server","yun.oidc.issuer=https://identity.example.test","yun.oidc.audience=msgflow-api",
    "yun.oidc.jwk-set-uri=https://identity.example.test/oauth2/jwks","msgflow.core.storage.enabled=true","msgflow.modules.workflow.enabled=true",
    "msgflow.modules.workflow.links.enabled=true","msgflow.modules.workflow.handoff.enabled=true","msgflow.modules.workflow.cards.enabled=true","msgflow.devflow.web-origin=https://devflow.example.test",
    "msgflow.identity.introspection-uri=https://identity.example.test/oauth2/introspect","msgflow.identity.introspection-client-id=test-client","msgflow.identity.introspection-client-secret=test-secret"})
@Import({IdentityHttpTest.TestJwks.class,DiscussionDraftCompletionHttpTest.Fixture.class})
class DiscussionDraftCompletionHttpTest {
    private static final RSAKey KEY=key();private static final UUID DRAFT=UUID.fromString("48ce90ea-6206-46a6-b00a-a2c7356a9046"),ITEM=UUID.fromString("48ce90ea-6206-46a6-b00a-a2c7356a9047");
    private static final AtomicBoolean complete=new AtomicBoolean(),itemAllowed=new AtomicBoolean();
    @LocalServerPort int port;@Autowired @org.springframework.beans.factory.annotation.Qualifier("dataSource") DataSource core;
    @Test void associatesOnlyAnExistingReceiptAndRechecksBothSystemsOnRetry()throws Exception {
        complete.set(false);itemAllowed.set(true);
        try(var c=core.getConnection();var s=c.createStatement()){
            s.execute("INSERT INTO msgflow_core_membership VALUES ('https://identity.example.test','tenant','complete-room','employee',TIMESTAMP '2020-01-01 00:00:00',FALSE,TRUE)");
            s.execute("INSERT INTO msgflow_core_message VALUES ('https://identity.example.test','tenant','complete-room','source',TIMESTAMP '2026-01-01 00:00:00','private message','employee')");
        }
        String token=IdentityHttpTest.jwt(true,"msgflow-api","at+jwt",false);String path="/api/discussion-draft-handoffs/"+DRAFT+"/complete";String body="{\"projectId\":\"project\"}";
        assertEquals(401,post(path,null,body).statusCode());assertEquals(404,post(path,token,body).statusCode());
        complete.set(true);var linked=post(path,token,body);assertEquals(200,linked.statusCode());assertTrue(linked.body().contains(ITEM.toString()));assertFalse(linked.body().contains("private message"));
        assertEquals(200,post(path,token,body).statusCode());
        var published=post("/api/work-items/project/"+ITEM+"/discussion-card",token,"{}");assertEquals(200,published.statusCode());
        var json=new com.fasterxml.jackson.databind.ObjectMapper().readTree(published.body());assertEquals("PUBLISHED",json.get("status").asText());
        var cardPath="/api/conversations/complete-room/messages/"+json.get("messageId").asText()+"/work-item-card";
        var card=get(cardPath,token);assertEquals(200,card.statusCode());assertTrue(card.body().contains("card title"));assertTrue(card.body().contains("#/work-item"));
        var again=post("/api/work-items/project/"+ITEM+"/discussion-card",token,"{}");assertEquals(json.get("messageId").asText(),new com.fasterxml.jackson.databind.ObjectMapper().readTree(again.body()).get("messageId").asText());
        itemAllowed.set(false);var restricted=get(cardPath,token);assertEquals(200,restricted.statusCode());assertTrue(restricted.body().contains("\"restricted\":true"));assertFalse(restricted.body().contains("card title"));
        itemAllowed.set(false);assertEquals(404,post(path,token,body).statusCode());itemAllowed.set(true);
        try(var c=core.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE WHERE conversation_id='complete-room'");}
        assertEquals(404,post(path,token,body).statusCode());
        assertEquals(404,get(cardPath,token).statusCode());
    }
    private HttpResponse<String> post(String path,String raw,String body)throws Exception{
        var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        if(raw!=null)b.header("Authorization","Bearer "+raw);return HttpClient.newHttpClient().send(b.build(),HttpResponse.BodyHandlers.ofString());
    }
    private HttpResponse<String> get(String path,String raw)throws Exception{
        var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).GET();
        if(raw!=null)b.header("Authorization","Bearer "+raw);return HttpClient.newHttpClient().send(b.build(),HttpResponse.BodyHandlers.ofString());
    }
    private static RSAKey key(){try{return new RSAKeyGenerator(2048).keyID("completion-key").generate();}catch(Exception e){throw new IllegalStateException(e);}}
    private static String devToken(){try{var now=Instant.now();var claims=new JWTClaimsSet.Builder().issuer("https://identity.example.test").subject("employee").audience("devflow-api").claim("tenant_id","tenant").claim("sid","session").claim("client_id","devflow").jwtID(UUID.randomUUID().toString()).issueTime(Date.from(now.minusSeconds(1))).expirationTime(Date.from(now.plusSeconds(120))).build();var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).type(new JOSEObjectType("at+jwt")).keyID(KEY.getKeyID()).build(),claims);jwt.sign(new RSASSASigner(KEY));return jwt.serialize();}catch(Exception e){throw new IllegalStateException(e);}}
    @TestConfiguration(proxyBeanMethods=false) @Profile("draft-completion-http-test") static class Fixture {
        @Bean(name="workflowDataSource") DataSource workflowDb()throws Exception{
            var db=new org.h2.jdbcx.JdbcDataSource();db.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
            try(var c=db.getConnection()){for(var path:List.of("/db/workflow/V1__discussion_link.sql","/db/workflow/V3__work_item_card.sql"))try(var in=getClass().getResourceAsStream(path)){org.h2.tools.RunScript.execute(c,new java.io.InputStreamReader(in,java.nio.charset.StandardCharsets.UTF_8));}}return db;
        }
        @Bean DevFlowWorkItemAuthorization gateway(){
            var identityRest=new RestTemplate();var identity=MockRestServiceServer.bindTo(identityRest).build();
            identity.expect(manyTimes(),requestTo("https://identity.example.test/dev-jwks")).andRespond(withSuccess(new JWKSet(KEY.toPublicJWK()).toString(),MediaType.APPLICATION_JSON));
            identity.expect(manyTimes(),requestTo("https://identity.example.test/dev-introspect")).andRespond(withSuccess("{\"active\":true,\"sub\":\"employee\"}",MediaType.APPLICATION_JSON));
            var devRest=new RestTemplate();var dev=MockRestServiceServer.bindTo(devRest).build();
            dev.expect(manyTimes(),requestTo("https://devflow.example.test/api/v1/tenants/tenant/projects/project/discussion-drafts/"+DRAFT+"/completion"))
                .andRespond(request->complete.get()?withSuccess("{\"workItemId\":\""+ITEM+"\",\"conversationId\":\"complete-room\",\"messageIds\":[\"source\"]}",MediaType.APPLICATION_JSON).createResponse(request):withResourceNotFound().createResponse(request));
            dev.expect(manyTimes(),requestTo("https://devflow.example.test/api/v1/tenants/tenant/projects/project/work-items/"+ITEM+"/discussion-access"))
                .andRespond(request->itemAllowed.get()?withSuccess("{\"canRead\":true,\"canLink\":true}",MediaType.APPLICATION_JSON).createResponse(request):withForbiddenRequest().createResponse(request));
            dev.expect(manyTimes(),requestTo("https://devflow.example.test/api/v1/tenants/tenant/projects/project/work-items/"+ITEM))
                .andRespond(request->itemAllowed.get()?withSuccess("{\"success\":true,\"result\":{\"id\":{\"value\":\""+ITEM+"\"},\"project\":{\"tenantId\":{\"value\":\"tenant\"},\"localId\":\"project\"},\"title\":\"card title\",\"type\":\"TASK\"}}",MediaType.APPLICATION_JSON).createResponse(request):withForbiddenRequest().createResponse(request));
            var idTransport=mock(TrustedOidcTransport.class);when(idTransport.restTemplate()).thenReturn(identityRest);var devTransport=mock(TrustedOidcTransport.class);when(devTransport.restTemplate()).thenReturn(devRest);
            String raw=devToken();return new DevFlowWorkItemAuthorization(URI.create("https://identity.example.test"),"devflow-api",URI.create("https://identity.example.test/dev-jwks"),URI.create("https://identity.example.test/dev-introspect"),"id","secret",idTransport,URI.create("https://devflow.example.test"),devTransport,()->raw);
        }
    }
}
