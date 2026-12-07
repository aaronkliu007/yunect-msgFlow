package com.yunect.msgflow.app;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.net.URI;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.yunect.foundation.oidc.OidcLiveIntrospection;
import org.yunect.foundation.oidc.OidcResourceServerConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.registration.*;
import org.springframework.security.oauth2.client.web.HttpSessionOAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.yunect.foundation.oidc.OidcClientConfiguration;
import org.yunect.foundation.oidc.OidcClientSecurityCustomizer;
import org.yunect.foundation.oidc.OidcSessionResourceBridge;
import org.yunect.foundation.oidc.TrustedOidcTransport;

/** Explicit single-instance server-side desktop login composition. */
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(prefix="msgflow.desktop.session",name="enabled",havingValue="true")
class DesktopSessionConfiguration {
    @Bean ClientRegistrationRepository desktopClientRegistrations(Environment env) {
        if(!present(env.getProperty("spring.data.redis.host"))&&!present(env.getProperty("spring.data.redis.url")))
            throw new IllegalStateException("Desktop login requires explicit Redis configuration");
        String scopes=env.getRequiredProperty("msgflow.desktop.oidc.scopes");
        var scopeSet=new LinkedHashSet<>(Arrays.stream(scopes.split(",",-1)).map(String::strip).toList());
        if(scopeSet.contains("")||!scopeSet.contains("openid"))throw new IllegalArgumentException("Desktop login requires OIDC scope");
        String clientId=env.getRequiredProperty("msgflow.desktop.oidc.client-id");
        String secret=env.getRequiredProperty("msgflow.desktop.oidc.client-secret");
        if(!present(clientId)||clientId.length()>128||!present(secret)||secret.length()>512)throw new IllegalArgumentException("Invalid desktop client");
        var registration=ClientRegistration.withRegistrationId("msgflow").clientId(clientId).clientSecret(secret)
            .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC).authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri(env.getRequiredProperty("msgflow.desktop.oidc.redirect-uri")).scope(scopeSet)
            .authorizationUri(env.getRequiredProperty("msgflow.desktop.oidc.authorization-uri"))
            .tokenUri(env.getRequiredProperty("msgflow.desktop.oidc.token-uri"))
            .jwkSetUri(env.getRequiredProperty("yun.oidc.jwk-set-uri")).issuerUri(env.getRequiredProperty("yun.oidc.issuer")).build();
        if(!env.getProperty("msgflow.devflow.session.enabled",Boolean.class,false))return new InMemoryClientRegistrationRepository(registration);
        String devClient=env.getRequiredProperty("msgflow.devflow.oidc.client-id"),devSecret=env.getRequiredProperty("msgflow.devflow.oidc.client-secret");
        if(!present(devClient)||devClient.length()>128||devClient.equals(clientId)||!present(devSecret)||devSecret.length()>512)throw new IllegalArgumentException("Invalid DevFlow client");
        var devScopes=new LinkedHashSet<>(Arrays.stream(env.getRequiredProperty("msgflow.devflow.oidc.scopes").split(",",-1)).map(String::strip).toList());
        if(devScopes.contains("")||!devScopes.contains("openid"))throw new IllegalArgumentException("DevFlow requires OIDC scope");
        var devflow=ClientRegistration.withClientRegistration(registration).registrationId("devflow").clientId(devClient).clientSecret(devSecret)
            .redirectUri(env.getRequiredProperty("msgflow.devflow.oidc.redirect-uri")).scope(devScopes).build();
        return new InMemoryClientRegistrationRepository(registration,devflow);
    }
    @Bean OAuth2AuthorizedClientRepository desktopAuthorizedClients() {return new HttpSessionOAuth2AuthorizedClientRepository();}
    @Bean OAuth2AuthorizedClientManager desktopAuthorizedClientManager(ClientRegistrationRepository registrations,
            OAuth2AuthorizedClientRepository clients,TrustedOidcTransport transport) {
        return OidcClientConfiguration.singleInstanceRefreshingAuthorizedClientManager(registrations,clients,transport);
    }
    @Bean OidcClientSecurityCustomizer desktopSecurity(OAuth2AuthorizedClientManager clients,JwtDecoder decoder,
            ClientRegistrationRepository registrations,OAuth2AuthorizedClientRepository stored,TrustedOidcTransport transport,
            ObjectProvider<AuthorizationRequestRepository<OAuth2AuthorizationRequest>> requests,Environment env) {
        java.util.function.BiPredicate<org.springframework.security.oauth2.jwt.Jwt,org.springframework.security.oauth2.core.oidc.user.OidcUser> check=(jwt,user)->{
            String tokenTenant=jwt.getClaimAsString("tenant_id"),loginTenant=user.getIdToken().getClaimAsString("tenant_id");
            Object sid=jwt.getClaims().get("sid");
            return present(tokenTenant)&&Objects.equals(tokenTenant,loginTenant)&&sid instanceof String value
                &&present(value)&&value.length()<=256&&value.chars().noneMatch(Character::isISOControl);
        };
        jakarta.servlet.Filter secondary=env.getProperty("msgflow.devflow.session.enabled",Boolean.class,false)
            ?OidcClientConfiguration.secondaryAuthorizationCodeFilter(registrations,stored,requests.getObject(),transport,clients,decoder,"msgflow","devflow",check):null;
        return http->{
            http.logout(logout->logout.logoutSuccessHandler((request,response,authentication)->{
                response.setHeader("Cache-Control","no-store");response.setStatus(jakarta.servlet.http.HttpServletResponse.SC_NO_CONTENT);
            }));
            http.addFilterAfter(new OidcSessionResourceBridge(clients,decoder,request->{
                String path=request.getServletPath();return "/api".equals(path)||path.startsWith("/api/");
            },check),BearerTokenAuthenticationFilter.class);
            if(secondary!=null)http.addFilterBefore(secondary,org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter.class);
        };
    }
    @Bean @ConditionalOnProperty(prefix="msgflow.devflow.session",name="enabled",havingValue="true")
    DevFlowSessionCredentials serverSessionDevFlowCredentials(OAuth2AuthorizedClientManager clients,TrustedOidcTransport transport,Environment env) {
        var local=OidcResourceServerConfiguration.decoder(URI.create(env.getRequiredProperty("yun.oidc.issuer")),env.getRequiredProperty("msgflow.devflow.audience"),
            URI.create(env.getRequiredProperty("yun.oidc.jwk-set-uri")),transport.restTemplate());
        var live=OidcLiveIntrospection.decoder(local,URI.create(env.getRequiredProperty("msgflow.identity.introspection-uri")),
            env.getRequiredProperty("msgflow.identity.introspection-client-id"),env.getRequiredProperty("msgflow.identity.introspection-client-secret"),transport.restTemplate());
        return new ServerSessionDevFlowCredentials(clients,live);
    }
    private static boolean present(String value){return value!=null&&!value.isBlank();}
}
