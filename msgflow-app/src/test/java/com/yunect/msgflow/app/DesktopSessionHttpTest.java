package com.yunect.msgflow.app;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@EnabledIfSystemProperty(named="msgflow.desktop-session-http-test",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.MOCK,properties={
    "spring.profiles.active=desktop-session-http-test","yun.oidc.mode=client-and-resource-server",
    "yun.oidc.issuer=https://identity.example.test","yun.oidc.audience=msgflow-api","yun.oidc.jwk-set-uri=https://identity.example.test/oauth2/jwks",
    "yun.oidc.namespace=msgflow-test","msgflow.desktop.session.enabled=true","msgflow.core.storage.enabled=true","msgflow.core.direct.enabled=true",
    "msgflow.core.directory.enabled=true","msgflow.directory.administrators=tenant:employee",
    "msgflow.desktop.oidc.client-id=desktop","msgflow.desktop.oidc.client-secret=test-secret",
    "msgflow.desktop.oidc.redirect-uri=https://msgflow.example.test/login/oauth2/code/msgflow",
    "msgflow.desktop.oidc.authorization-uri=https://identity.example.test/oauth2/authorize",
    "msgflow.desktop.oidc.token-uri=https://identity.example.test/oauth2/token","msgflow.desktop.oidc.scopes=openid,msgflow.read",
    "spring.data.redis.host=redis.example.test","msgflow.devflow.session.enabled=true","msgflow.devflow.audience=devflow-api",
    "msgflow.devflow.oidc.client-id=dev-client","msgflow.devflow.oidc.client-secret=test-secret",
    "msgflow.devflow.oidc.redirect-uri=https://msgflow.example.test/oauth2/authorized/devflow","msgflow.devflow.oidc.scopes=openid,devflow.read",
    "msgflow.identity.introspection-uri=https://identity.example.test/oauth2/introspect",
    "msgflow.identity.introspection-client-id=test-client","msgflow.identity.introspection-client-secret=test-secret",
    "msgflow.im.credentials.enabled=true"})
@Import({IdentityHttpTest.TestJwks.class,DesktopSessionHttpTest.TestPorts.class})
class DesktopSessionHttpTest {
    @Autowired WebApplicationContext context;
    @Autowired DataSource dataSource;
    @Autowired OAuth2AuthorizedClientRepository clients;
    @Autowired ClientRegistrationRepository registrations;
    @Autowired IdentityHttpTest.Status status;
    @Test void sessionUsesLiveAccessTokenAndKeepsCsrfAndTenantBoundaries() throws Exception {
        status.active.set(true);status.unavailable.set(false);
        try(var c=dataSource.getConnection()) {
            for(var path:List.of("/db/core/V2__direct_conversation.sql","/db/core/V3__employee_directory.sql","/db/core/V4__directory_roles.sql","/db/core/V5__directory_audit.sql"))
                try(var in=getClass().getResourceAsStream(path)){org.h2.tools.RunScript.execute(c,new java.io.InputStreamReader(in,java.nio.charset.StandardCharsets.UTF_8));}
        }
        try(var c=dataSource.getConnection();var s=c.createStatement()) {s.execute("INSERT INTO msgflow_core_membership VALUES ('https://identity.example.test','tenant','room','employee',TIMESTAMP '2020-01-01 00:00:00',FALSE,TRUE)");}
        var now=Instant.now();var auth=login(now,"tenant");var session=new MockHttpSession();
        var source=new MockHttpServletRequest();source.setSession(session);
        var token=IdentityHttpTest.jwt(true,"msgflow-api","at+jwt",false);
        clients.saveAuthorizedClient(new OAuth2AuthorizedClient(registrations.findByRegistrationId("msgflow"),auth.getName(),
            new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER,token,now.minusSeconds(1),now.plusSeconds(120),Set.of("openid"))),auth,source,new MockHttpServletResponse());
        var mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(forwardedUrl("index.html"));
        mvc.perform(get("/index.html")).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("/assets/desktop.js")));
        mvc.perform(get("/assets/desktop.js")).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("/api/conversations")));
        mvc.perform(get("/api/identity/me").servletPath("/api/identity/me").session(session).with(authentication(auth))).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("employee")));
        var securityContext=org.springframework.security.core.context.SecurityContextHolder.createEmptyContext();securityContext.setAuthentication(auth);
        session.setAttribute(org.springframework.security.web.context.HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,securityContext);
        mvc.perform(post("/api/im/credentials").servletPath("/api/im/credentials").session(session).with(authentication(auth)).contentType("application/json").content("{}"))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/im/credentials").servletPath("/api/im/credentials").session(session).with(authentication(auth)).with(csrf()).contentType("application/json").content("{}"))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("tenant-employee")));
        var employee="{\"subjectId\":\"employee\",\"displayName\":\"本人\",\"organization\":\"研发\",\"enabled\":true,\"version\":0}";
        var peer="{\"subjectId\":\"peer\",\"displayName\":\"同事\",\"organization\":\"研发\",\"enabled\":true,\"version\":0}";
        mvc.perform(put("/api/directory/employees").servletPath("/api/directory/employees").session(session).with(authentication(auth)).contentType("application/json").content(employee)).andExpect(status().isForbidden());
        mvc.perform(put("/api/directory/employees").servletPath("/api/directory/employees").session(session).with(authentication(auth)).with(csrf()).contentType("application/json").content(employee)).andExpect(status().isOk());
        mvc.perform(put("/api/directory/employees").servletPath("/api/directory/employees").session(session).with(authentication(auth)).with(csrf()).contentType("application/json").content(peer)).andExpect(status().isOk());
        mvc.perform(get("/api/contacts").servletPath("/api/contacts").session(session).with(authentication(auth)).param("keyword","同事")).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("peer")));
        mvc.perform(get("/api/devflow/session").servletPath("/api/devflow/session").session(session).with(authentication(auth)))
            .andExpect(status().isOk()).andExpect(content().json("{\"connected\":false}"));
        var devToken=IdentityHttpTest.jwtForClient("devflow-api","dev-client");
        clients.saveAuthorizedClient(new OAuth2AuthorizedClient(registrations.findByRegistrationId("devflow"),auth.getName(),
            new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER,devToken,now.minusSeconds(1),now.plusSeconds(120),Set.of("openid"))),auth,source,new MockHttpServletResponse());
        mvc.perform(get("/api/devflow/session").servletPath("/api/devflow/session").session(session).with(authentication(auth)))
            .andExpect(status().isOk()).andExpect(content().json("{\"connected\":true}"));
        var differentSession=IdentityHttpTest.jwtForClient("devflow-api","dev-client","another-session");
        clients.saveAuthorizedClient(new OAuth2AuthorizedClient(registrations.findByRegistrationId("devflow"),auth.getName(),
            new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER,differentSession,now.minusSeconds(1),now.plusSeconds(120),Set.of("openid"))),auth,source,new MockHttpServletResponse());
        mvc.perform(get("/api/devflow/session").servletPath("/api/devflow/session").session(session).with(authentication(auth)))
            .andExpect(status().isOk()).andExpect(content().json("{\"connected\":false}"));
        clients.saveAuthorizedClient(new OAuth2AuthorizedClient(registrations.findByRegistrationId("devflow"),auth.getName(),
            new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER,devToken,now.minusSeconds(1),now.plusSeconds(120),Set.of("openid"))),auth,source,new MockHttpServletResponse());
        mvc.perform(get("/oauth2/authorized/devflow").servletPath("/oauth2/authorized/devflow").session(session).with(authentication(auth)))
            .andExpect(status().isSeeOther()).andExpect(header().string("Location","/?devflow=connected"));
        mvc.perform(post("/api/conversations/room/messages").servletPath("/api/conversations/room/messages").session(session).with(authentication(auth)).contentType("application/json").content("{\"messageId\":\"one\",\"content\":\"hello\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/conversations/room/messages").servletPath("/api/conversations/room/messages").session(session).with(authentication(auth)).with(csrf()).contentType("application/json").content("{\"messageId\":\"one\",\"content\":\"hello\"}"))
            .andExpect(status().isOk());
        mvc.perform(post("/api/direct-conversations").servletPath("/api/direct-conversations").session(session).with(authentication(auth)).contentType("application/json").content("{\"targetSubjectId\":\"peer\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/direct-conversations").servletPath("/api/direct-conversations").session(session).with(authentication(auth)).with(csrf()).contentType("application/json").content("{\"targetSubjectId\":\"peer\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.conversationId").isNotEmpty());
        mvc.perform(get("/api/identity/me").servletPath("/api/identity/me").session(session).with(authentication(auth)).header("Authorization","Bearer invalid")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/identity/me").servletPath("/api/identity/me").session(session).with(authentication(login(now,"other")))).andExpect(status().isUnauthorized());
        status.active.set(false);mvc.perform(get("/api/identity/me").servletPath("/api/identity/me").session(session).with(authentication(auth))).andExpect(status().isUnauthorized());
        status.active.set(true);status.unavailable.set(true);mvc.perform(get("/api/identity/me").servletPath("/api/identity/me").session(session).with(authentication(auth))).andExpect(status().isServiceUnavailable());
    }
    private OAuth2AuthenticationToken login(Instant now,String tenant){
        var id=new OidcIdToken("id",now.minusSeconds(1),now.plusSeconds(120),Map.of("iss","https://identity.example.test","sub","employee","aud",List.of("desktop"),"tenant_id",tenant,"sid","protocol-session"));
        return new OAuth2AuthenticationToken(new DefaultOidcUser(List.of(),id),List.of(),"msgflow");
    }
    @TestConfiguration(proxyBeanMethods=false) @Profile("desktop-session-http-test")
    static class TestPorts {
        @Bean StringRedisTemplate redis(){return mock(StringRedisTemplate.class);}
    }
}
