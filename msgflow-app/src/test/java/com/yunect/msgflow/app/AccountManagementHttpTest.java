package com.yunect.msgflow.app;

import com.yunect.msgflow.identity.JdbcIdentityBootstrap;
import com.yunect.msgflow.identity.api.AccountManagement;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.yunect.foundation.security.Pbkdf2PasswordHasher;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="msgflow.account-http-test",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "yun.oidc.mode=resource-server","yun.oidc.issuer=https://identity.example.test","yun.oidc.audience=msgflow-api",
    "yun.oidc.jwk-set-uri=https://identity.example.test/oauth2/jwks","server.forward-headers-strategy=framework",
    "msgflow.accounts.enabled=true","msgflow.identity.introspection-uri=https://identity.example.test/oauth2/introspect",
    "msgflow.identity.introspection-client-id=test-client","msgflow.identity.introspection-client-secret=test-secret"})
@Import({IdentityHttpTest.TestJwks.class,AccountManagementHttpTest.AccountFixture.class})
class AccountManagementHttpTest {
    @LocalServerPort int port;
    @Autowired IdentityHttpTest.Status identityStatus;
    @Test void requiresSecureAuthenticatedAccountAdministrator() throws Exception {
        String owner=IdentityHttpTest.jwtForSubject("employee"),peer=IdentityHttpTest.jwtForSubject("peer");
        String create="{\"loginName\":\"peer-login\",\"subjectId\":\"peer\",\"password\":\"valid-pass-123\"}";
        assertEquals(401,request("POST","/api/accounts",null,create,true).statusCode());
        assertEquals(403,request("POST","/api/accounts",owner,create,false).statusCode());
        assertEquals(403,request("POST","/api/accounts",IdentityHttpTest.jwt(false,"msgflow-api","at+jwt",false),create,true).statusCode());
        assertEquals(403,request("POST","/api/accounts",peer,create,true).statusCode());
        assertEquals(403,request("POST","/api/accounts",IdentityHttpTest.jwtWithTenant("other"),create,true).statusCode());
        var weak=request("POST","/api/accounts",owner,"{\"loginName\":\"peer-login\",\"subjectId\":\"peer\",\"password\":\"weak\"}",true);
        assertEquals(400,weak.statusCode());assertFalse(weak.body().contains("weak"));
        var made=request("POST","/api/accounts",owner,create,true);assertEquals(204,made.statusCode());assertTrue(made.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        assertEquals(409,request("PUT","/api/accounts/status",owner,"{\"loginName\":\"admin-login\",\"version\":0,\"enabled\":false}",true).statusCode());
        assertEquals(204,request("PUT","/api/accounts/administrators",owner,"{\"subjectId\":\"peer\",\"enabled\":true}",true).statusCode());
        assertEquals(204,request("PUT","/api/accounts/password",peer,"{\"loginName\":\"peer-login\",\"version\":0,\"password\":\"different-pass-123\"}",true).statusCode());
        assertEquals(204,request("PUT","/api/accounts/administrators",owner,"{\"subjectId\":\"peer\",\"enabled\":false}",true).statusCode());
        assertEquals(403,request("PUT","/api/accounts/password",peer,"{\"loginName\":\"peer-login\",\"version\":1,\"password\":\"different-pass-123\"}",true).statusCode());
        identityStatus.active.set(false);
        assertEquals(401,request("PUT","/api/accounts/status",owner,"{\"loginName\":\"peer-login\",\"version\":1,\"enabled\":false}",true).statusCode());
    }
    private HttpResponse<String> request(String method,String path,String token,String body,boolean secure)throws Exception {
        var b=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).header("Content-Type","application/json");
        if(secure)b.header("X-Forwarded-Proto","https");if(token!=null)b.header("Authorization","Bearer "+token);
        return HttpClient.newHttpClient().send(b.method(method,HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
    }
    @TestConfiguration(proxyBeanMethods=false) static class AccountFixture {
        @Bean(name="accountDataSource") DataSource accountDataSource() throws Exception {
            var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
            try(var c=ds.getConnection()) {for(String name:new String[]{"V1__account.sql","V2__account_audit.sql","V3__account_administrator.sql","V4__bootstrap.sql"})
                try(var in=getClass().getResourceAsStream("/db/identity/"+name)){assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}}
            new JdbcIdentityBootstrap(ds,new Pbkdf2PasswordHasher()).create(new AccountManagement.Actor("https://identity.example.test","tenant","employee"),"admin-login","initial-pass-123".toCharArray());
            return ds;
        }
    }
}
