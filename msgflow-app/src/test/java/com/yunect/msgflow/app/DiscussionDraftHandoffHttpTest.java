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
import java.util.concurrent.atomic.*;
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
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

@EnabledIfSystemProperty(named="msgflow.draft-handoff-http-test",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "spring.profiles.active=draft-handoff-http-test","yun.oidc.mode=resource-server","yun.oidc.issuer=https://identity.example.test","yun.oidc.audience=msgflow-api",
    "yun.oidc.jwk-set-uri=https://identity.example.test/oauth2/jwks","msgflow.core.storage.enabled=true","msgflow.modules.workflow.enabled=true",
    "msgflow.modules.workflow.handoff.enabled=true","msgflow.devflow.web-origin=https://devflow.example.test","msgflow.identity.introspection-uri=https://identity.example.test/oauth2/introspect",
    "msgflow.identity.introspection-client-id=test-client","msgflow.identity.introspection-client-secret=test-secret"})
@Import({IdentityHttpTest.TestJwks.class,DiscussionDraftHandoffHttpTest.Fixture.class})
class DiscussionDraftHandoffHttpTest {
    private static final RSAKey KEY=key();private static final UUID DRAFT=UUID.fromString("48ce90ea-6206-46a6-b00a-a2c7356a9046");
    private static final AtomicInteger sent=new AtomicInteger();private static final AtomicBoolean available=new AtomicBoolean(true);
    private static final AtomicReference<String> token=new AtomicReference<>();
    @LocalServerPort int port;@Autowired DataSource db;
    @Test void onlyCurrentEmployeeAndVisibleMessagesReachDevFlow() throws Exception {
        sent.set(0);available.set(true);token.set(devToken("employee","tenant"));
        try(var c=db.getConnection();var s=c.createStatement()) {
            s.execute("INSERT INTO msgflow_core_membership VALUES ('https://identity.example.test','tenant','room-handoff','employee',TIMESTAMP '2020-01-01 00:00:00',FALSE,TRUE)");
            s.execute("INSERT INTO msgflow_core_message VALUES ('https://identity.example.test','tenant','room-handoff','m1',TIMESTAMP '2026-01-01 00:00:00','private source','employee')");
        }
        var employee=IdentityHttpTest.jwt(true,"msgflow-api","at+jwt",false);
        var body="{\"draftId\":\""+DRAFT+"\",\"projectId\":\"project\",\"conversationId\":\"room-handoff\",\"messageIds\":[\"m1\"],\"text\":\"user edited\"}";
        assertEquals(401,request(null,body).statusCode());
        var success=request(employee,body);assertEquals(200,success.statusCode());assertTrue(success.body().contains("https://devflow.example.test/#/discussion-draft?tenant=tenant&project=project&id="+DRAFT));assertFalse(success.body().contains("private source"));assertFalse(success.body().contains("user edited"));assertEquals(1,sent.get());
        var restored=recover(employee);assertEquals(200,restored.statusCode());assertFalse(restored.body().contains("private source"));assertFalse(restored.body().contains("user edited"));
        assertEquals(404,request(employee,body.replace("m1","missing")).statusCode());assertEquals(1,sent.get());
        token.set(devToken("peer","tenant"));assertEquals(403,request(employee,body).statusCode());assertEquals(1,sent.get());
        token.set(devToken("employee","tenant"));available.set(false);assertEquals(503,request(employee,body).statusCode());assertEquals(2,sent.get());
        available.set(true);try(var c=db.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE WHERE conversation_id='room-handoff'");}
        assertEquals(404,request(employee,body).statusCode());assertEquals(404,recover(employee).statusCode());assertEquals(2,sent.get());
    }
    private HttpResponse<String> request(String raw,String body)throws Exception {
        var builder=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/discussion-draft-handoffs")).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        if(raw!=null)builder.header("Authorization","Bearer "+raw);return HttpClient.newHttpClient().send(builder.build(),HttpResponse.BodyHandlers.ofString());
    }
    private HttpResponse<String> recover(String raw)throws Exception {
        var builder=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/discussion-draft-handoffs/"+DRAFT+"?projectId=project")).GET();
        if(raw!=null)builder.header("Authorization","Bearer "+raw);return HttpClient.newHttpClient().send(builder.build(),HttpResponse.BodyHandlers.ofString());
    }
    private static RSAKey key(){try{return new RSAKeyGenerator(2048).keyID("handoff-key").generate();}catch(Exception e){throw new IllegalStateException(e);}}
    private static String devToken(String subject,String tenant)throws Exception {
        var now=Instant.now();var claims=new JWTClaimsSet.Builder().issuer("https://identity.example.test").subject(subject).audience("devflow-api").claim("tenant_id",tenant).claim("sid","session").claim("client_id","devflow").jwtID(UUID.randomUUID().toString()).issueTime(Date.from(now.minusSeconds(1))).expirationTime(Date.from(now.plusSeconds(120))).build();
        var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).type(new JOSEObjectType("at+jwt")).keyID(KEY.getKeyID()).build(),claims);jwt.sign(new RSASSASigner(KEY));return jwt.serialize();
    }
    @TestConfiguration(proxyBeanMethods=false) @Profile("draft-handoff-http-test") static class Fixture {
        @Bean com.yunect.msgflow.workflow.api.DiscussionLinks links(){return mock(com.yunect.msgflow.workflow.api.DiscussionLinks.class);}
        @Bean DevFlowWorkItemAuthorization gateway() {
            var identityRest=new RestTemplate();var identity=MockRestServiceServer.bindTo(identityRest).build();
            identity.expect(manyTimes(),requestTo("https://identity.example.test/dev-jwks")).andRespond(withSuccess(new JWKSet(KEY.toPublicJWK()).toString(),MediaType.APPLICATION_JSON));
            identity.expect(manyTimes(),requestTo("https://identity.example.test/dev-introspect")).andRespond(request->withSuccess("{\"active\":true,\"sub\":\"employee\"}",MediaType.APPLICATION_JSON).createResponse(request));
            var devRest=new RestTemplate();var devServer=MockRestServiceServer.bindTo(devRest).ignoreExpectOrder(true).build();
            devServer.expect(manyTimes(),requestTo("https://devflow.example.test/api/v1/tenants/tenant/projects/project/discussion-drafts/"+DRAFT+"/completion")).andRespond(withStatus(org.springframework.http.HttpStatus.NOT_FOUND));
            devServer.expect(manyTimes(),requestTo("https://devflow.example.test/api/v1/tenants/tenant/projects/project/discussion-drafts/"+DRAFT))
              .andRespond(request->{if(request.getMethod()==org.springframework.http.HttpMethod.GET)return withSuccess("{\"id\":\""+DRAFT+"\",\"project\":{\"tenantId\":{\"value\":\"tenant\"},\"localId\":\"project\"},\"text\":\"user edited\",\"conversationId\":\"room-handoff\",\"messageIds\":[\"m1\"]}",MediaType.APPLICATION_JSON).createResponse(request);
                  if(request.getMethod()!=org.springframework.http.HttpMethod.PUT)throw new AssertionError("Unexpected method");
                  content().json("{\"text\":\"user edited\",\"conversationId\":\"room-handoff\",\"messageIds\":[\"m1\"]}").match(request);
                  sent.incrementAndGet();return available.get()?withNoContent().createResponse(request):withServerError().createResponse(request);});
            var idTransport=mock(TrustedOidcTransport.class);when(idTransport.restTemplate()).thenReturn(identityRest);
            var devTransport=mock(TrustedOidcTransport.class);when(devTransport.restTemplate()).thenReturn(devRest);
            return new DevFlowWorkItemAuthorization(URI.create("https://identity.example.test"),"devflow-api",URI.create("https://identity.example.test/dev-jwks"),URI.create("https://identity.example.test/dev-introspect"),"id","secret",idTransport,URI.create("https://devflow.example.test"),devTransport,token::get);
        }
    }
}
