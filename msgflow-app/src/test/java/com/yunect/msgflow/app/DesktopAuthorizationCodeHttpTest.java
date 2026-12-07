package com.yunect.msgflow.app;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.*;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;
import org.yunect.foundation.oidc.TrustedOidcTransport;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Product login composition over HTTP; Identity and Redis are test substitutes. */
@EnabledIfSystemProperty(named="msgflow.desktop-login-code-test",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "yun.oidc.mode=client-and-resource-server","yun.oidc.issuer=https://identity.example.test",
    "yun.oidc.audience=msgflow-api","yun.oidc.jwk-set-uri=https://identity.example.test/oauth2/jwks",
    "yun.oidc.namespace=msgflow-code-test","yun.oidc.secure-cookies=false","msgflow.desktop.session.enabled=true",
    "msgflow.desktop.oidc.client-id=desktop","msgflow.desktop.oidc.client-secret=test-secret",
    "msgflow.desktop.oidc.redirect-uri=https://msgflow.example.test/login/oauth2/code/msgflow",
    "msgflow.desktop.oidc.authorization-uri=https://identity.example.test/oauth2/authorize",
    "msgflow.desktop.oidc.token-uri=https://identity.example.test/oauth2/token","msgflow.desktop.oidc.scopes=openid,msgflow.read",
    "spring.data.redis.host=redis.example.test","server.servlet.session.cookie.secure=false","server.forward-headers-strategy=framework",
    "msgflow.devflow.session.enabled=true","msgflow.devflow.audience=devflow-api",
    "msgflow.devflow.oidc.client-id=dev-client","msgflow.devflow.oidc.client-secret=test-secret",
    "msgflow.devflow.oidc.redirect-uri=https://msgflow.example.test/oauth2/authorized/devflow","msgflow.devflow.oidc.scopes=openid,devflow.read",
    "msgflow.identity.introspection-uri=https://identity.example.test/oauth2/introspect",
    "msgflow.identity.introspection-client-id=test-client","msgflow.identity.introspection-client-secret=test-secret"})
@Import(DesktopAuthorizationCodeHttpTest.Fixture.class)
class DesktopAuthorizationCodeHttpTest {
    @LocalServerPort int port;
    @Autowired Fixture.State state;
    @org.junit.jupiter.api.BeforeEach void resetFixture(){state.active.set(true);state.calls.set(0);state.secondarySid.set("test-session");}
    private HttpResponse<String> get(HttpClient client,String path)throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).GET().build(),HttpResponse.BodyHandlers.ofString());
    }
    private HttpResponse<String> secondaryCallback(HttpClient client,String state)throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/oauth2/authorized/devflow?code=dev-code&state="+URLEncoder.encode(state,StandardCharsets.UTF_8)))
            .header("Forwarded","proto=https;host=msgflow.example.test").GET().build(),HttpResponse.BodyHandlers.ofString());
    }
    private String beginSecondary(HttpClient browser)throws Exception {
        var start=get(browser,"/oauth2/authorization/devflow");assertEquals(302,start.statusCode());
        var params=UriComponentsBuilder.fromUriString(start.headers().firstValue("location").orElseThrow()).build().getQueryParams();
        assertEquals("S256",params.getFirst("code_challenge_method"));state.challenge.set(params.getFirst("code_challenge"));
        return URLDecoder.decode(params.getFirst("state"),StandardCharsets.UTF_8);
    }
    @Test void localLogoutRequiresCsrfAndInvalidatesTheDesktopSession() throws Exception {
        state.active.set(true);var cookies=new CookieManager();var browser=HttpClient.newBuilder().cookieHandler(cookies).followRedirects(HttpClient.Redirect.NEVER).build();
        var start=get(browser,"/oauth2/authorization/msgflow");var query=UriComponentsBuilder.fromUriString(start.headers().firstValue("location").orElseThrow()).build().getQueryParams();
        state.challenge.set(query.getFirst("code_challenge"));state.nonce.set(URLDecoder.decode(query.getFirst("nonce"),StandardCharsets.UTF_8));
        String value=URLDecoder.decode(query.getFirst("state"),StandardCharsets.UTF_8);
        assertEquals(302,get(browser,"/login/oauth2/code/msgflow?code=test-code&state="+URLEncoder.encode(value,StandardCharsets.UTF_8)).statusCode());
        assertEquals(200,get(browser,"/api/identity/me").statusCode());
        URI endpoint=URI.create("http://127.0.0.1:"+port+"/logout");
        var missing=HttpRequest.newBuilder(endpoint).POST(HttpRequest.BodyPublishers.noBody()).build();
        assertEquals(403,browser.send(missing,HttpResponse.BodyHandlers.discarding()).statusCode());assertEquals(200,get(browser,"/api/identity/me").statusCode());
        var csrf=cookies.getCookieStore().getCookies().stream().filter(c->c.getName().equals("XSRF-TOKEN")).findFirst().orElseThrow().getValue();
        var logout=HttpRequest.newBuilder(endpoint).header("X-CSRF-TOKEN",csrf).POST(HttpRequest.BodyPublishers.noBody()).build();
        var result=browser.send(logout,HttpResponse.BodyHandlers.discarding());assertEquals(204,result.statusCode());
        assertTrue(result.headers().firstValue("cache-control").orElse("").contains("no-store"));assertEquals(401,get(browser,"/api/identity/me").statusCode());
        assertEquals(401,get(browser,"/oauth2/authorization/devflow").statusCode());
    }
    @Test void authorizationCodeEstablishesProductSessionAndRevocationStopsAccess() throws Exception {
        var browser=HttpClient.newBuilder().cookieHandler(new CookieManager()).followRedirects(HttpClient.Redirect.NEVER).build();
        assertEquals(401,get(browser,"/api/identity/me").statusCode());
        assertEquals(401,get(browser,"/oauth2/authorization/devflow").statusCode());
        var start=get(browser,"/oauth2/authorization/msgflow");assertEquals(302,start.statusCode());
        var redirect=UriComponentsBuilder.fromUriString(start.headers().firstValue("location").orElseThrow()).build();
        assertEquals("S256",redirect.getQueryParams().getFirst("code_challenge_method"));
        state.challenge.set(redirect.getQueryParams().getFirst("code_challenge"));
        state.nonce.set(URLDecoder.decode(redirect.getQueryParams().getFirst("nonce"),StandardCharsets.UTF_8));
        String value=URLDecoder.decode(redirect.getQueryParams().getFirst("state"),StandardCharsets.UTF_8);
        var other=HttpClient.newBuilder().cookieHandler(new CookieManager()).followRedirects(HttpClient.Redirect.NEVER).build();
        var foreign=get(other,"/login/oauth2/code/msgflow?code=test-code&state="+URLEncoder.encode(value,StandardCharsets.UTF_8));
        assertEquals(302,foreign.statusCode());assertTrue(foreign.headers().firstValue("location").orElseThrow().endsWith("/login?error"));assertEquals(0,state.calls.get());
        var callback=get(browser,"/login/oauth2/code/msgflow?code=test-code&state="+URLEncoder.encode(value,StandardCharsets.UTF_8));
        assertEquals(302,callback.statusCode());assertEquals("http://127.0.0.1:"+port+"/",callback.headers().firstValue("location").orElseThrow());
        var me=get(browser,"/api/identity/me");assertEquals(200,me.statusCode());assertTrue(me.body().contains("employee"));
        assertEquals(1,state.calls.get());assertTrue(get(browser,"/api/devflow/session").body().contains("false"));
        state.secondarySid.set("different-session");var mismatch=secondaryCallback(browser,beginSecondary(browser));
        assertEquals(302,mismatch.statusCode(),mismatch.headers().toString());assertTrue(get(browser,"/api/devflow/session").body().contains("false"));
        assertEquals(200,get(browser,"/api/identity/me").statusCode());
        state.secondarySid.set("test-session");var connected=secondaryCallback(browser,beginSecondary(browser));
        assertEquals(302,connected.statusCode(),connected.headers().toString());var status=get(browser,"/api/devflow/session");
        assertEquals(200,status.statusCode());assertEquals("{\"connected\":true}",status.body());assertTrue(status.headers().firstValue("cache-control").orElse("").contains("no-store"));
        assertEquals(200,get(browser,"/api/identity/me").statusCode());assertEquals(3,state.calls.get());
        state.active.set(false);assertEquals(401,get(browser,"/api/identity/me").statusCode());
        var replay=get(browser,"/login/oauth2/code/msgflow?code=test-code&state="+URLEncoder.encode(value,StandardCharsets.UTF_8));
        assertEquals(302,replay.statusCode());assertTrue(replay.headers().firstValue("location").orElseThrow().endsWith("/login?error"));
        assertEquals(3,state.calls.get());
    }
    @TestConfiguration(proxyBeanMethods=false)
    static class Fixture {
        static final RSAKey KEY=key();
        static RSAKey key(){try{return new RSAKeyGenerator(2048).keyID("test").generate();}catch(Exception e){throw new IllegalStateException(e);}}
        static class State {final AtomicReference<String> nonce=new AtomicReference<>(),challenge=new AtomicReference<>(),secondarySid=new AtomicReference<>("test-session");final AtomicInteger calls=new AtomicInteger();final AtomicBoolean active=new AtomicBoolean(true);}
        @Bean State state(){return new State();}
        @Bean StringRedisTemplate redis(){
            var redis=mock(StringRedisTemplate.class);var entries=new ConcurrentHashMap<String,String>();
            @SuppressWarnings("unchecked") var values=(org.springframework.data.redis.core.ValueOperations<String,String>)mock(org.springframework.data.redis.core.ValueOperations.class);
            when(redis.opsForValue()).thenReturn(values);when(values.get(anyString())).thenAnswer(c->entries.get(c.getArgument(0)));
            doAnswer(c->{List<String> keys=c.getArgument(1);Object[] args=(Object[])c.getRawArguments()[2];if(args.length==1){entries.put(keys.get(1),(String)args[0]);return 1L;}return entries.remove(keys.get(1));}).when(redis).execute(any(RedisScript.class),anyList(),any(Object[].class));
            doAnswer(c->{List<String> keys=c.getArgument(1);return entries.remove(keys.get(1));}).when(redis).execute(any(RedisScript.class),anyList());return redis;
        }
        @Bean TrustedOidcTransport transport(State state){
            var rest=new RestTemplate();var server=MockRestServiceServer.bindTo(rest).ignoreExpectOrder(true).build();
            server.expect(manyTimes(),requestTo("https://identity.example.test/oauth2/jwks")).andRespond(withSuccess(new JWKSet(KEY.toPublicJWK()).toString(),MediaType.APPLICATION_JSON));
            server.expect(manyTimes(),requestTo("https://identity.example.test/oauth2/introspect")).andRespond(request->withSuccess(state.active.get()?"{\"active\":true,\"sub\":\"employee\"}":"{\"active\":false}",MediaType.APPLICATION_JSON).createResponse(request));
            server.expect(manyTimes(),requestTo("https://identity.example.test/oauth2/token")).andRespond(request->{
                try {
                    state.calls.incrementAndGet();var fields=new HashMap<String,String>();for(String part:((MockClientHttpRequest)request).getBodyAsString().split("&")){var pair=part.split("=",2);fields.put(pair[0],URLDecoder.decode(pair.length==2?pair[1]:"",StandardCharsets.UTF_8));}
                    boolean secondary="dev-code".equals(fields.get("code"));assertTrue(secondary||"test-code".equals(fields.get("code")));var verifier=fields.get("code_verifier");assertNotNull(verifier);
                    assertEquals(state.challenge.get(),Base64.getUrlEncoder().withoutPadding().encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII))));
                    var now=Instant.now();var id=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("test").build(),new JWTClaimsSet.Builder().issuer("https://identity.example.test").subject("employee").audience("desktop").claim("tenant_id","tenant").claim("nonce",state.nonce.get()).issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(120))).build());id.sign(new RSASSASigner(KEY));
                    var access=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).type(new JOSEObjectType("at+jwt")).keyID("test").build(),new JWTClaimsSet.Builder().issuer("https://identity.example.test").subject("employee").audience(secondary?"devflow-api":"msgflow-api").claim("tenant_id","tenant").claim("client_id",secondary?"dev-client":"desktop").claim("sid",secondary?state.secondarySid.get():"test-session").jwtID("test-id").issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(120))).build());access.sign(new RSASSASigner(KEY));
                    return withSuccess("{\"access_token\":\""+access.serialize()+"\",\"token_type\":\"Bearer\",\"expires_in\":120,\"id_token\":\""+id.serialize()+"\"}",MediaType.APPLICATION_JSON).createResponse(request);
                }catch(Exception e){throw new java.io.IOException(e);}
            });
            var transport=mock(TrustedOidcTransport.class);when(transport.restTemplate()).thenReturn(rest);return transport;
        }
    }
}
