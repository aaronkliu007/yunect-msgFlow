package com.yunect.msgflow.app;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ServerSessionDevFlowCredentialsTest {
    @AfterEach void reset(){RequestContextHolder.resetRequestAttributes();SecurityContextHolder.clearContext();}
    @Test void usesOnlyClientStoredForCurrentAuthenticatedSession(){
        var manager=mock(OAuth2AuthorizedClientManager.class);var provider=new ServerSessionDevFlowCredentials(manager,value->jwt("employee","tenant","same-session","devflow-client"));
        SecurityContextHolder.getContext().setAuthentication(new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt("employee","tenant","same-session","msgflow-client"),List.of()));
        var auth=login("employee");var session=new MockHttpSession();var context=SecurityContextHolder.createEmptyContext();context.setAuthentication(auth);
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,context);
        var request=new MockHttpServletRequest();request.setSession(session);var response=new MockHttpServletResponse();
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request,response));
        var now=Instant.now();var registration=ClientRegistration.withRegistrationId("devflow").clientId("devflow-client").clientSecret("secret")
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE).redirectUri("https://product.test/callback")
            .scope("openid").authorizationUri("https://identity.test/authorize").tokenUri("https://identity.test/token").build();
        var token=new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER,"session-devflow-token",now,now.plusSeconds(300),Set.of("openid"));
        when(manager.authorize(any())).thenAnswer(call->{var input=(org.springframework.security.oauth2.client.OAuth2AuthorizeRequest)call.getArgument(0);
            assertEquals("devflow",input.getClientRegistrationId());assertSame(auth,input.getPrincipal());
            assertSame(request,input.getAttribute(jakarta.servlet.http.HttpServletRequest.class.getName()));
            assertSame(response,input.getAttribute(jakarta.servlet.http.HttpServletResponse.class.getName()));
            return new OAuth2AuthorizedClient(registration,"employee",token);});
        assertEquals("session-devflow-token",provider.currentToken());
        request.addHeader("Authorization","Bearer external");assertNull(provider.currentToken());verify(manager,times(1)).authorize(any());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest(),response));assertNull(provider.currentToken());
    }
    @Test void rejectsOtherPrincipalOrRegistrationAndUnauthenticatedSessions(){
        var manager=mock(OAuth2AuthorizedClientManager.class);var provider=new ServerSessionDevFlowCredentials(manager,value->jwt("employee","tenant","same-session","devflow-client"));
        SecurityContextHolder.getContext().setAuthentication(new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt("employee","tenant","same-session","msgflow-client"),List.of()));
        var session=new MockHttpSession();var request=new MockHttpServletRequest();request.setSession(session);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request,new MockHttpServletResponse()));
        assertNull(provider.currentToken());verifyNoInteractions(manager);
        var context=SecurityContextHolder.createEmptyContext();context.setAuthentication(login("employee"));session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,context);
        var now=Instant.now();var reg=ClientRegistration.withRegistrationId("other").clientId("client").clientSecret("secret").authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri("https://product.test/callback").scope("openid").authorizationUri("https://identity.test/authorize").tokenUri("https://identity.test/token").build();
        var token=new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER,"bad",now,now.plusSeconds(300));
        when(manager.authorize(any())).thenReturn(new OAuth2AuthorizedClient(reg,"employee",token));assertNull(provider.currentToken());
        var devflow=ClientRegistration.withClientRegistration(reg).registrationId("devflow").build();
        when(manager.authorize(any())).thenReturn(new OAuth2AuthorizedClient(devflow,"other",token));assertNull(provider.currentToken());
    }
    @Test void realAuthorizedClientManagerReadsOnlyTheCurrentServerSession(){
        var reg=ClientRegistration.withRegistrationId("devflow").clientId("client").clientSecret("secret")
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE).redirectUri("https://product.test/callback").scope("openid")
            .authorizationUri("https://identity.test/authorize").tokenUri("https://identity.test/token").build();
        var repository=new org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository();
        var transport=mock(org.yunect.foundation.oidc.TrustedOidcTransport.class);when(transport.restTemplate()).thenReturn(new org.springframework.web.client.RestTemplate());
        var manager=org.yunect.foundation.oidc.OidcClientConfiguration.singleInstanceRefreshingAuthorizedClientManager(
            new org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository(reg),repository,transport);
        var provider=new ServerSessionDevFlowCredentials(manager,value->jwt("employee","tenant","same-session","client"));
        SecurityContextHolder.getContext().setAuthentication(new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt("employee","tenant","same-session","msgflow-client"),List.of()));var auth=login("employee");var now=Instant.now();
        var session=new MockHttpSession();var ctx=SecurityContextHolder.createEmptyContext();ctx.setAuthentication(auth);
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,ctx);
        var req=new MockHttpServletRequest();req.setSession(session);var resp=new MockHttpServletResponse();
        repository.saveAuthorizedClient(new OAuth2AuthorizedClient(reg,"employee",new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER,"user-token",now,now.plusSeconds(300))),auth,req,resp);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(req,resp));assertEquals("user-token",provider.currentToken());
        var other=new MockHttpSession();var otherContext=SecurityContextHolder.createEmptyContext();otherContext.setAuthentication(login("employee"));
        other.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,otherContext);var otherRequest=new MockHttpServletRequest();otherRequest.setSession(other);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(otherRequest,resp));assertNull(provider.currentToken());
    }
    @Test void acceptsOnlyLiveDevFlowTokenBoundToTheCurrentEmployeeSession(){
        var manager=mock(OAuth2AuthorizedClientManager.class);
        var decoder=mock(org.springframework.security.oauth2.jwt.JwtDecoder.class);
        var provider=new ServerSessionDevFlowCredentials(manager,decoder);
        var session=new MockHttpSession();var context=SecurityContextHolder.createEmptyContext();context.setAuthentication(login("employee"));
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,context);
        var request=new MockHttpServletRequest();request.setSession(session);RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request,new MockHttpServletResponse()));
        var reg=ClientRegistration.withRegistrationId("devflow").clientId("devflow-client").clientSecret("secret")
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE).redirectUri("https://product.test/callback").scope("openid")
            .authorizationUri("https://identity.test/authorize").tokenUri("https://identity.test/token").build();
        var now=Instant.now();var access=new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER,"devflow-token",now,now.plusSeconds(300));
        when(manager.authorize(any())).thenReturn(new OAuth2AuthorizedClient(reg,"employee",access));
        SecurityContextHolder.getContext().setAuthentication(new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt("employee","tenant","same-session","msgflow-client"),List.of()));
        when(decoder.decode("devflow-token")).thenReturn(jwt("employee","tenant","same-session","devflow-client"));
        assertTrue(SecurityContextHolder.getContext().getAuthentication().isAuthenticated());
        assertEquals("devflow-token",provider.currentToken());
        when(decoder.decode("devflow-token")).thenReturn(jwt("employee","tenant","different-session","devflow-client"));assertNull(provider.currentToken());
        when(decoder.decode("devflow-token")).thenReturn(jwt("employee","different-tenant","same-session","devflow-client"));assertNull(provider.currentToken());
        when(decoder.decode("devflow-token")).thenReturn(jwt("other","tenant","same-session","devflow-client"));assertNull(provider.currentToken());
        when(decoder.decode("devflow-token")).thenReturn(jwt("employee","tenant","same-session","wrong-client"));assertNull(provider.currentToken());
        when(decoder.decode("devflow-token")).thenThrow(new org.springframework.security.oauth2.jwt.BadJwtException("inactive"));assertNull(provider.currentToken());
        doThrow(new org.springframework.security.oauth2.jwt.JwtException("unavailable")).when(decoder).decode("devflow-token");assertThrows(org.springframework.security.oauth2.jwt.JwtException.class,provider::currentToken);
    }
    private static org.springframework.security.oauth2.jwt.Jwt jwt(String subject,String tenant,String sid,String client){
        var now=Instant.now();return org.springframework.security.oauth2.jwt.Jwt.withTokenValue("signed-test-token").header("alg","RS256")
            .issuer("https://identity.test").subject(subject).issuedAt(now).expiresAt(now.plusSeconds(300))
            .claim("tenant_id",tenant).claim("sid",sid).claim("client_id",client).build();
    }
    private static OAuth2AuthenticationToken login(String subject){var now=Instant.now();var id=new OidcIdToken("id",now,now.plusSeconds(300),Map.of("iss","https://identity.test","sub",subject,"aud",List.of("client"),"tenant_id","tenant"));return new OAuth2AuthenticationToken(new DefaultOidcUser(List.of(),id),List.of(),"msgflow");}
}
