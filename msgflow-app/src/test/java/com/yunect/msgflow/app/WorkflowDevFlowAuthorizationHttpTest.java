package com.yunect.msgflow.app;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.*;
import com.yunect.msgflow.workflow.api.WorkItemAuthorization;
import java.net.URI;
import java.net.http.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import org.yunect.foundation.oidc.TrustedOidcTransport;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

@EnabledIfSystemProperty(named="msgflow.workflow-devflow-http-test",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "spring.profiles.active=workflow-devflow-http-test","yun.oidc.mode=resource-server","yun.oidc.issuer=https://identity.example.test","yun.oidc.audience=msgflow-api",
    "yun.oidc.jwk-set-uri=https://identity.example.test/oauth2/jwks","msgflow.core.storage.enabled=true",
    "msgflow.modules.workflow.enabled=true","msgflow.modules.workflow.links.enabled=true",
    "msgflow.identity.introspection-uri=https://identity.example.test/oauth2/introspect",
    "msgflow.identity.introspection-client-id=test-client","msgflow.identity.introspection-client-secret=test-secret"})
@Import({IdentityHttpTest.TestJwks.class,WorkflowDevFlowAuthorizationHttpTest.TestConfig.class})
class WorkflowDevFlowAuthorizationHttpTest {
    private static final String ITEM="48ce90ea-6206-46a6-b00a-a2c7356a9046";
    private static final RSAKey KEY=key();
    private static final AtomicReference<String> devToken=new AtomicReference<>();
    private static final AtomicBoolean itemAllowed=new AtomicBoolean(true), itemAvailable=new AtomicBoolean(true), identityActive=new AtomicBoolean(true), identityAvailable=new AtomicBoolean(true);
    @LocalServerPort int port;
    @Autowired DataSource dataSource;
    @Test void independentTokenAndCurrentPermissionsProtectLinkAndReturn() throws Exception {
        itemAllowed.set(true);itemAvailable.set(true);identityActive.set(true);identityAvailable.set(true);devToken.set(token("employee","tenant","devflow-api"));
        try(var c=dataSource.getConnection();var s=c.createStatement()) {
            s.execute("INSERT INTO msgflow_core_membership VALUES ('https://identity.example.test','tenant','room-link','employee',TIMESTAMP '2020-01-01 00:00:00',FALSE,TRUE)");
            s.execute("INSERT INTO msgflow_core_message VALUES ('https://identity.example.test','tenant','room-link','source-1',TIMESTAMP '2026-01-01 00:00:00','private decision','employee')");
        }
        String msgToken=IdentityHttpTest.jwt(true,"msgflow-api","at+jwt",false);
        String path="/api/work-items/project/"+ITEM+"/discussion-source";
        String body="{\"conversationId\":\"room-link\",\"messageIds\":[\"source-1\"]}";
        assertEquals(200,request("POST",path,msgToken,body).statusCode());
        var result=request("GET",path,msgToken,null);assertEquals(200,result.statusCode());assertTrue(result.body().contains("source-1"));assertFalse(result.body().contains("private decision"));
        devToken.set(token("peer","tenant","devflow-api"));assertEquals(404,request("GET",path,msgToken,null).statusCode());
        devToken.set(token("employee","other","devflow-api"));assertEquals(404,request("GET",path,msgToken,null).statusCode());
        devToken.set(token("employee","tenant","msgflow-api"));assertEquals(404,request("GET",path,msgToken,null).statusCode());
        devToken.set(token("employee","tenant","devflow-api"));identityActive.set(false);assertEquals(404,request("GET",path,msgToken,null).statusCode());
        identityActive.set(true);identityAvailable.set(false);assertEquals(503,request("GET",path,msgToken,null).statusCode());
        identityAvailable.set(true);itemAllowed.set(false);assertEquals(404,request("GET",path,msgToken,null).statusCode());
        itemAllowed.set(true);itemAvailable.set(false);assertEquals(503,request("GET",path,msgToken,null).statusCode());
        itemAvailable.set(true);
        try(var c=dataSource.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE WHERE conversation_id='room-link'");}
        assertEquals(404,request("GET",path,msgToken,null).statusCode());
    }
    private HttpResponse<String> request(String method,String path,String token,String body)throws Exception{
        var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).header("Authorization","Bearer "+token);
        if(body==null)b.GET();else b.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        return HttpClient.newHttpClient().send(b.build(),HttpResponse.BodyHandlers.ofString());
    }
    private static RSAKey key(){try{return new RSAKeyGenerator(2048).keyID("devflow-key").generate();}catch(Exception ex){throw new IllegalStateException(ex);}}
    private static String token(String subject,String tenant,String audience)throws Exception{
        var now=Instant.now();var claims=new JWTClaimsSet.Builder().issuer("https://identity.example.test").subject(subject).audience(audience).claim("tenant_id",tenant).claim("sid","dev-session").claim("client_id","devflow-client").jwtID(UUID.randomUUID().toString()).issueTime(Date.from(now.minusSeconds(1))).expirationTime(Date.from(now.plusSeconds(120))).build();
        var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).type(new JOSEObjectType("at+jwt")).keyID(KEY.getKeyID()).build(),claims);jwt.sign(new RSASSASigner(KEY));return jwt.serialize();
    }
    @TestConfiguration(proxyBeanMethods=false)
    @org.springframework.context.annotation.Profile("workflow-devflow-http-test")
    static class TestConfig {
        @Bean(name="workflowDataSource") DataSource workflowDb()throws Exception{
            var db=new org.h2.jdbcx.JdbcDataSource();db.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
            try(var c=db.getConnection();var input=getClass().getResourceAsStream("/db/workflow/V1__discussion_link.sql")){org.h2.tools.RunScript.execute(c,new java.io.InputStreamReader(input,java.nio.charset.StandardCharsets.UTF_8));}return db;
        }
        @Bean WorkItemAuthorization workItemAuthorization() {
            var identityRest=new RestTemplate();var identity=MockRestServiceServer.bindTo(identityRest).build();
            identity.expect(manyTimes(),requestTo("https://identity.example.test/dev-jwks")).andRespond(withSuccess(new JWKSet(KEY.toPublicJWK()).toString(),MediaType.APPLICATION_JSON));
            identity.expect(manyTimes(),requestTo("https://identity.example.test/dev-introspect")).andRespond(request->{
                if(!identityAvailable.get())return withServerError().createResponse(request);
                if(!identityActive.get())return withSuccess("{\"active\":false}",MediaType.APPLICATION_JSON).createResponse(request);
                String form=((MockClientHttpRequest)request).getBodyAsString();String value=Arrays.stream(form.split("&")).filter(x->x.startsWith("token=")).findFirst().orElseThrow().substring(6);
                try{String subject=SignedJWT.parse(java.net.URLDecoder.decode(value,java.nio.charset.StandardCharsets.UTF_8)).getJWTClaimsSet().getSubject();return withSuccess("{\"active\":true,\"sub\":\""+subject+"\"}",MediaType.APPLICATION_JSON).createResponse(request);}
                catch(java.text.ParseException ex){throw new java.io.IOException(ex);}
            });
            var devRest=new RestTemplate();MockRestServiceServer.bindTo(devRest).build().expect(manyTimes(),requestTo("https://devflow.example.test/api/v1/tenants/tenant/projects/project/work-items/"+ITEM+"/discussion-access"))
                .andRespond(request->{if(!itemAvailable.get())return withServerError().createResponse(request);if(!itemAllowed.get())return withForbiddenRequest().createResponse(request);return withSuccess("{\"canRead\":true,\"canLink\":true}",MediaType.APPLICATION_JSON).createResponse(request);});
            var idTransport=mock(TrustedOidcTransport.class);when(idTransport.restTemplate()).thenReturn(identityRest);
            var devTransport=mock(TrustedOidcTransport.class);when(devTransport.restTemplate()).thenReturn(devRest);
            return new DevFlowWorkItemAuthorization(URI.create("https://identity.example.test"),"devflow-api",URI.create("https://identity.example.test/dev-jwks"),URI.create("https://identity.example.test/dev-introspect"),"id","secret",idTransport,URI.create("https://devflow.example.test"),devTransport,devToken::get);
        }
    }
}
