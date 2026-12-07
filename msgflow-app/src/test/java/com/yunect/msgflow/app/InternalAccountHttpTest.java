package com.yunect.msgflow.app;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.yunect.foundation.security.InMemoryFixedWindowRateLimitPolicy;
import org.yunect.foundation.security.RateLimitPolicy;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="msgflow.internal-account-http-test",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "yun.oidc.mode=resource-server","yun.oidc.issuer=https://identity.example.test","yun.oidc.audience=msgflow-api",
    "yun.oidc.jwk-set-uri=https://identity.example.test/oauth2/jwks","server.forward-headers-strategy=framework",
    "msgflow.accounts.enabled=true","msgflow.accounts.internal.enabled=true","msgflow.accounts.internal.client-id=identity-service",
    "msgflow.identity.introspection-uri=https://identity.example.test/oauth2/introspect",
    "msgflow.identity.introspection-client-id=test-client","msgflow.identity.introspection-client-secret=test-secret"})
@Import({IdentityHttpTest.TestJwks.class,AccountManagementHttpTest.AccountFixture.class,InternalAccountHttpTest.Limiter.class})
class InternalAccountHttpTest {
    @LocalServerPort int port;
    @Autowired IdentityHttpTest.Status status;
    @Test void verifiedMachineCanAuthenticateAndCheckStateButEmployeesAndRevokedTokensCannot() throws Exception {
        String path="/internal/identity/accounts/authenticate";
        String body="{\"tenantId\":\"tenant\",\"loginName\":\"admin-login\",\"password\":\"initial-pass-123\"}";
        String machine=IdentityHttpTest.machineJwt("identity-service","tenant","msgflow.account.verify");
        assertEquals(401,post(path,null,body,true).statusCode());
        assertEquals(403,post(path,IdentityHttpTest.jwtForSubject("employee"),body,true).statusCode());
        assertEquals(403,post(path,IdentityHttpTest.machineJwt("identity-service","tenant","msgflow.read"),body,true).statusCode());
        assertEquals(403,post(path,machine,body,false).statusCode());
        var ok=post(path,machine,body,true); assertEquals(200,ok.statusCode());
        assertTrue(ok.body().contains("employee"));assertTrue(ok.body().contains("credentialVersion"));
        assertFalse(ok.body().contains("initial-pass"));assertTrue(ok.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        assertEquals(422,post(path,machine,body.replace("initial-pass-123","incorrect"),true).statusCode());
        assertEquals(403,post(path,machine,body.replace("tenant","other"),true).statusCode());
        var state=post("/internal/identity/accounts/state",machine,"{\"tenantId\":\"tenant\",\"subjectId\":\"employee\"}",true);
        assertEquals(200,state.statusCode()); assertTrue(state.body().contains("true"));
        status.active.set(false); assertEquals(401,post(path,machine,body,true).statusCode());
    }
    private HttpResponse<String> post(String path,String token,String body,boolean secure)throws Exception {
        var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).header("Content-Type","application/json");
        if(secure)b.header("X-Forwarded-Proto","https"); if(token!=null)b.header("Authorization","Bearer "+token);
        return HttpClient.newHttpClient().send(b.POST(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
    }
    @TestConfiguration(proxyBeanMethods=false) static class Limiter {
        @Bean(name="identityLoginRateLimit") RateLimitPolicy limit() {return new InMemoryFixedWindowRateLimitPolicy(100,Duration.ofMinutes(1),Clock.systemUTC());}
    }
}
