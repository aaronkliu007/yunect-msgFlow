package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.ContactEligibility;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="msgflow.direct-http-test",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "yun.oidc.mode=resource-server","yun.oidc.issuer=https://identity.example.test","yun.oidc.audience=msgflow-api",
    "yun.oidc.jwk-set-uri=https://identity.example.test/oauth2/jwks","msgflow.core.storage.enabled=true","msgflow.core.direct.enabled=true",
    "msgflow.identity.introspection-uri=https://identity.example.test/oauth2/introspect","msgflow.identity.introspection-client-id=test-client","msgflow.identity.introspection-client-secret=test-secret"})
@Import({IdentityHttpTest.TestJwks.class,DirectConversationHttpTest.Fixture.class})
class DirectConversationHttpTest {
    private static final AtomicBoolean eligible=new AtomicBoolean(true);
    @Autowired DataSource dataSource;@LocalServerPort int port;
    @Test void authenticatedEmployeesCanOpenOnePrivateChatAndRevokedMemberLosesAccess() throws Exception {
        try(var c=dataSource.getConnection();var in=getClass().getResourceAsStream("/db/core/V2__direct_conversation.sql")) {assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}
        String alice=IdentityHttpTest.jwtForSubject("employee"),bob=IdentityHttpTest.jwtForSubject("peer");
        assertEquals(401,post("/api/direct-conversations",null,"{\"targetSubjectId\":\"peer\"}").statusCode());
        var opened=post("/api/direct-conversations",alice,"{\"targetSubjectId\":\"peer\"}");assertEquals(200,opened.statusCode());
        assertTrue(opened.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        String id=new com.fasterxml.jackson.databind.ObjectMapper().readTree(opened.body()).get("conversationId").asText();
        var other=post("/api/direct-conversations",bob,"{\"targetSubjectId\":\"employee\"}");assertEquals(200,other.statusCode());
        assertEquals(id,new com.fasterxml.jackson.databind.ObjectMapper().readTree(other.body()).get("conversationId").asText());
        assertEquals(200,post("/api/conversations/"+id+"/messages",alice,"{\"messageId\":\"one\",\"content\":\"hello\"}").statusCode());
        var received=get("/api/conversations/"+id+"/messages/one",bob);assertEquals(200,received.statusCode());assertTrue(received.body().contains("hello"));
        assertEquals(404,post("/api/direct-conversations",IdentityHttpTest.jwtWithTenant("other"),"{\"targetSubjectId\":\"peer\"}").statusCode());
        eligible.set(false);assertEquals(404,post("/api/direct-conversations",alice,"{\"targetSubjectId\":\"peer\"}").statusCode());eligible.set(true);
        try(var c=dataSource.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE WHERE subject_id='peer'");}
        assertEquals(404,get("/api/conversations/"+id+"/messages/one",bob).statusCode());
        assertEquals(404,post("/api/direct-conversations",alice,"{\"targetSubjectId\":\"peer\"}").statusCode());
    }
    private HttpResponse<String> post(String path,String token,String body)throws Exception{return request(path,token,body);}
    private HttpResponse<String> get(String path,String token)throws Exception{return request(path,token,null);}
    private HttpResponse<String> request(String path,String token,String body)throws Exception {
        var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path));
        if(token!=null)b.header("Authorization","Bearer "+token);
        if(body==null)b.GET();else b.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        return HttpClient.newHttpClient().send(b.build(),HttpResponse.BodyHandlers.ofString());
    }
    @TestConfiguration(proxyBeanMethods=false) static class Fixture {
        @Bean ContactEligibility eligibility(){return (actor,target)->eligible.get()&&actor.tenantId().equals("tenant")
            &&((actor.subjectId().equals("employee")&&target.equals("peer"))||(actor.subjectId().equals("peer")&&target.equals("employee")));}
    }
}
