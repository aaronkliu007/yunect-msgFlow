package com.yunect.msgflow.app;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jwt.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.*;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.*;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import org.yunect.foundation.oidc.TrustedOidcTransport;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Real product HTTP and session composition; Identity, Redis and loopback transport are test substitutes. */
@EnabledIfSystemProperty(named="msgflow.cross-product-session-test",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "yun.oidc.mode=client-and-resource-server","yun.oidc.issuer=https://identity.example.test","yun.oidc.audience=msgflow-api",
    "yun.oidc.jwk-set-uri=https://identity.example.test/oauth2/jwks","yun.oidc.namespace=msgflow-cross-session","yun.oidc.secure-cookies=false",
    "msgflow.desktop.session.enabled=true","msgflow.desktop.oidc.client-id=desktop","msgflow.desktop.oidc.client-secret=test-secret",
    "msgflow.desktop.oidc.redirect-uri=https://msgflow.example.test/login/oauth2/code/msgflow",
    "msgflow.desktop.oidc.authorization-uri=https://identity.example.test/oauth2/authorize","msgflow.desktop.oidc.token-uri=https://identity.example.test/oauth2/token",
    "msgflow.desktop.oidc.scopes=openid,msgflow.read","spring.data.redis.host=redis.example.test","server.servlet.session.cookie.secure=false","server.forward-headers-strategy=framework",
    "msgflow.devflow.session.enabled=true","msgflow.devflow.audience=devflow","msgflow.devflow.oidc.client-id=test-client","msgflow.devflow.oidc.client-secret=test-secret",
    "msgflow.devflow.oidc.redirect-uri=https://msgflow.example.test/oauth2/authorized/devflow","msgflow.devflow.oidc.scopes=openid,devflow.read",
    "msgflow.identity.introspection-uri=https://identity.example.test/oauth2/introspect","msgflow.identity.introspection-client-id=test-client","msgflow.identity.introspection-client-secret=test-secret",
    "msgflow.core.storage.enabled=true","msgflow.modules.workflow.enabled=true","msgflow.modules.workflow.links.enabled=true",
    "msgflow.modules.workflow.handoff.enabled=true","msgflow.devflow.web-origin=https://devflow.example.test",
    "msgflow.devflow.authorization.enabled=true","msgflow.devflow.origin=https://devflow.example.test"})
@Import({IdentityHttpTest.TestJwks.class,DesktopAuthorizationCodeHttpTest.Fixture.class,CrossProductSessionNetworkTest.Fixture.class})
class CrossProductSessionNetworkTest {
    @LocalServerPort int port;
    @Autowired @Qualifier("dataSource") DataSource core;
    @Autowired DesktopAuthorizationCodeHttpTest.Fixture.State state;
    private final CookieManager cookies=new CookieManager();
    private final HttpClient browser=HttpClient.newBuilder().cookieHandler(cookies).followRedirects(HttpClient.Redirect.NEVER).build();
    private HttpResponse<String> get(String path)throws Exception{return request(path,null,false);}
    private HttpResponse<String> request(String path,String body,boolean forwarded)throws Exception {
        var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path));
        if(forwarded)b.header("Forwarded","proto=https;host=msgflow.example.test");
        if(body==null)b.GET();else {var csrf=cookies.getCookieStore().getCookies().stream().filter(c->c.getName().equals("XSRF-TOKEN")).findFirst().orElseThrow().getValue();b.header("X-CSRF-TOKEN",csrf).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body));}
        return browser.send(b.build(),HttpResponse.BodyHandlers.ofString());
    }
    private String initiate(String client)throws Exception {
        var response=get("/oauth2/authorization/"+client);assertEquals(302,response.statusCode());
        var p=UriComponentsBuilder.fromUriString(response.headers().firstValue("location").orElseThrow()).build().getQueryParams();
        assertEquals("S256",p.getFirst("code_challenge_method"));state.challenge.set(p.getFirst("code_challenge"));
        if(p.getFirst("nonce")!=null)state.nonce.set(URLDecoder.decode(p.getFirst("nonce"),StandardCharsets.UTF_8));
        return URLEncoder.encode(URLDecoder.decode(p.getFirst("state"),StandardCharsets.UTF_8),StandardCharsets.UTF_8);
    }
    @Test void loggedInEmployeeHandsOffAndReturnsToDiscussion() throws Exception {
        var meta=metadata();String devToken=meta.get("token").asString();int devPort=meta.get("port").asInt();
        try(var c=core.getConnection();var s=c.createStatement()){s.execute("INSERT INTO msgflow_core_membership VALUES ('https://identity.example.test','tenant','room','employee',TIMESTAMP '2020-01-01 00:00:00',TRUE,TRUE)");}
        assertEquals(401,get("/api/identity/me").statusCode());
        assertEquals(302,get("/login/oauth2/code/msgflow?code=test-code&state="+initiate("msgflow")).statusCode());
        assertEquals(200,get("/api/identity/me").statusCode());
        assertEquals(302,request("/oauth2/authorized/devflow?code=dev-code&state="+initiate("devflow"),null,true).statusCode());
        assertEquals("{\"connected\":true}",get("/api/devflow/session").body());
        var projects=get("/api/discussion-projects");assertEquals(200,projects.statusCode());assertTrue(projects.body().contains("测试项目"));
        var noCsrf=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/conversations/room/messages")).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString("{\"messageId\":\"no-csrf\",\"content\":\"denied\"}")).build();
        assertEquals(403,browser.send(noCsrf,HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(200,request("/api/conversations/room/messages","{\"messageId\":\"m1\",\"content\":\"session source\"}",false).statusCode());
        var id=UUID.randomUUID();var draft="{\"draftId\":\""+id+"\",\"projectId\":\"project\",\"conversationId\":\"room\",\"messageIds\":[\"m1\"],\"text\":\"edited\"}";
        assertEquals(200,request("/api/discussion-draft-handoffs",draft,false).statusCode());
        var path="http://127.0.0.1:"+devPort+"/api/v1/tenants/tenant/projects/project/discussion-drafts/"+id+"/confirm";
        var confirm=HttpRequest.newBuilder(URI.create(path)).header("Authorization","Bearer "+devToken).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString("{\"title\":\"Session test\",\"type\":\"TASK\",\"description\":\"edited\"}")).build();
        var created=HttpClient.newHttpClient().send(confirm,HttpResponse.BodyHandlers.ofString());assertEquals(200,created.statusCode());
        var item=tools.jackson.databind.json.JsonMapper.shared().readTree(created.body()).get("workItemId").asString();
        assertEquals(200,request("/api/discussion-draft-handoffs/"+id+"/complete","{\"projectId\":\"project\"}",false).statusCode());
        var source=get("/api/work-items/project/"+item+"/discussion-source");assertEquals(200,source.statusCode());assertTrue(source.body().contains("m1"));
        assertTrue(get("/api/conversations/room/messages/m1").body().contains("session source"));
        try(var c=core.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE WHERE conversation_id='room'");}
        assertEquals(404,get("/api/work-items/project/"+item+"/discussion-source").statusCode());
        try(var c=core.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_membership SET active=TRUE WHERE conversation_id='room'");}
        var revoke=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+devPort+"/api/v1/__fixture/revoke")).header("Authorization","Bearer "+devToken).header("X-Test-Control",meta.get("control").asString()).POST(HttpRequest.BodyPublishers.noBody()).build();
        assertEquals(204,HttpClient.newHttpClient().send(revoke,HttpResponse.BodyHandlers.discarding()).statusCode());
        assertEquals(404,get("/api/work-items/project/"+item+"/discussion-source").statusCode());
        var deniedProjects=get("/api/discussion-projects");assertEquals(200,deniedProjects.statusCode());assertFalse(deniedProjects.body().contains("测试项目"));
    }
    static tools.jackson.databind.JsonNode metadata()throws Exception {return tools.jackson.databind.json.JsonMapper.shared().readTree(Files.readString(Path.of(System.getenv("DEVFLOW_CROSS_TEST_DIR"),"ready.json"),StandardCharsets.UTF_8));}
    @TestConfiguration(proxyBeanMethods=false)
    @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="msgflow.cross-product-session-test",havingValue="true")
    static class Fixture {
        @Bean(name="workflowDataSource") DataSource workflow()throws Exception {var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");try(var c=ds.getConnection();var in=getClass().getResourceAsStream("/db/workflow/V1__discussion_link.sql")){RunScript.execute(c,new java.io.InputStreamReader(in,StandardCharsets.UTF_8));}return ds;}
        @Bean @Primary TrustedOidcTransport sessionTransport(DesktopAuthorizationCodeHttpTest.Fixture.State state)throws Exception {
            var keys=new ArrayList<>(JWKSet.parse(metadata().get("jwks").asString()).getKeys());keys.add(DesktopAuthorizationCodeHttpTest.Fixture.KEY.toPublicJWK());
            var rest=new RestTemplate();var server=MockRestServiceServer.bindTo(rest).ignoreExpectOrder(true).build();
            server.expect(manyTimes(),requestTo("https://identity.example.test/oauth2/jwks")).andRespond(withSuccess(new JWKSet(keys).toString(),MediaType.APPLICATION_JSON));
            server.expect(manyTimes(),requestTo("https://identity.example.test/oauth2/introspect")).andRespond(withSuccess("{\"active\":true,\"sub\":\"employee\"}",MediaType.APPLICATION_JSON));
            server.expect(manyTimes(),requestTo("https://identity.example.test/oauth2/token")).andRespond(req->{try{
                var form=new HashMap<String,String>();for(String part:((MockClientHttpRequest)req).getBodyAsString().split("&")){var p=part.split("=",2);form.put(p[0],URLDecoder.decode(p.length==2?p[1]:"",StandardCharsets.UTF_8));}
                var verifier=form.get("code_verifier");assertNotNull(verifier);assertEquals(state.challenge.get(),Base64.getUrlEncoder().withoutPadding().encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII))));
                if("dev-code".equals(form.get("code")))return withSuccess("{\"access_token\":\""+metadata().get("token").asString()+"\",\"token_type\":\"Bearer\",\"expires_in\":120}",MediaType.APPLICATION_JSON).createResponse(req);
                assertEquals("test-code",form.get("code"));var now=Instant.now();var key=DesktopAuthorizationCodeHttpTest.Fixture.KEY;
                var id=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(),new JWTClaimsSet.Builder().issuer("https://identity.example.test").subject("employee").audience("desktop").claim("tenant_id","tenant").claim("nonce",state.nonce.get()).issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(120))).build());id.sign(new RSASSASigner(key));
                var token=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).type(new JOSEObjectType("at+jwt")).keyID("test").build(),new JWTClaimsSet.Builder().issuer("https://identity.example.test").subject("employee").audience("msgflow-api").claim("tenant_id","tenant").claim("client_id","desktop").claim("sid","session-a").jwtID("session-test").issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(120))).build());token.sign(new RSASSASigner(key));
                return withSuccess("{\"access_token\":\""+token.serialize()+"\",\"token_type\":\"Bearer\",\"expires_in\":120,\"id_token\":\""+id.serialize()+"\"}",MediaType.APPLICATION_JSON).createResponse(req);
            }catch(Exception e){throw new java.io.IOException(e);}});
            var transport=mock(TrustedOidcTransport.class);when(transport.restTemplate()).thenReturn(rest);return transport;
        }
        @Bean @Primary DevFlowWorkItemAuthorization gateway(DevFlowSessionCredentials credentials,TrustedOidcTransport identity)throws Exception {
            var transport=mock(TrustedOidcTransport.class);when(transport.restTemplate()).thenReturn(new RestTemplate());
            return new DevFlowWorkItemAuthorization(URI.create("https://identity.example.test"),"devflow",URI.create("https://identity.example.test/oauth2/jwks"),URI.create("https://identity.example.test/oauth2/introspect"),"test-client","test-secret",identity,URI.create("http://127.0.0.1:"+metadata().get("port").asInt()),transport,credentials::currentToken);
        }
    }
}
