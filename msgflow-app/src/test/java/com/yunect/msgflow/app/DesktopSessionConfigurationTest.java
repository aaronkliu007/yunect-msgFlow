package com.yunect.msgflow.app;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.yunect.foundation.oidc.OidcClientSecurityCustomizer;
import org.yunect.foundation.oidc.TrustedOidcTransport;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DesktopSessionConfigurationTest {
    @Test void requiresExplicitLoginConfigurationAndPreservesDisabledDefault() {
        var transport=mock(TrustedOidcTransport.class);when(transport.restTemplate()).thenReturn(new org.springframework.web.client.RestTemplate());
        var runner=new ApplicationContextRunner().withUserConfiguration(DesktopSessionConfiguration.class)
            .withBean(TrustedOidcTransport.class,()->transport).withBean(JwtDecoder.class,()->mock(JwtDecoder.class));
        runner.run(ctx->assertThat(ctx).doesNotHaveBean(ClientRegistrationRepository.class));
        runner.withPropertyValues("msgflow.desktop.session.enabled=true").run(ctx->assertThat(ctx).hasFailed());
        runner.withPropertyValues("msgflow.desktop.session.enabled=true","yun.oidc.issuer=https://identity.test",
            "yun.oidc.jwk-set-uri=https://identity.test/jwks","msgflow.desktop.oidc.client-id=client",
            "msgflow.desktop.oidc.client-secret=test-secret","msgflow.desktop.oidc.redirect-uri=https://msgflow.test/login/oauth2/code/msgflow",
            "msgflow.desktop.oidc.authorization-uri=https://identity.test/authorize","msgflow.desktop.oidc.token-uri=https://identity.test/token",
            "msgflow.desktop.oidc.scopes=openid,msgflow.read","spring.data.redis.host=redis.test")
            .run(ctx->{assertThat(ctx).hasSingleBean(ClientRegistrationRepository.class).hasSingleBean(OAuth2AuthorizedClientManager.class)
                .hasSingleBean(OidcClientSecurityCustomizer.class);var registration=ctx.getBean(ClientRegistrationRepository.class).findByRegistrationId("msgflow");
                assertEquals("client",registration.getClientId());assertTrue(registration.getScopes().contains("openid"));});
    }
    @Test void secondaryClientRequiresSeparateExplicitRegistrationAndSessionPorts() {
        var transport=mock(TrustedOidcTransport.class);when(transport.restTemplate()).thenReturn(new org.springframework.web.client.RestTemplate());
        @SuppressWarnings("unchecked") var requests=(org.springframework.security.oauth2.client.web.AuthorizationRequestRepository<org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest>)mock(org.springframework.security.oauth2.client.web.AuthorizationRequestRepository.class);
        var runner=new ApplicationContextRunner().withUserConfiguration(DesktopSessionConfiguration.class)
            .withBean(TrustedOidcTransport.class,()->transport).withBean(JwtDecoder.class,()->mock(JwtDecoder.class))
            .withBean(org.springframework.security.oauth2.client.web.AuthorizationRequestRepository.class,()->requests)
            .withPropertyValues("msgflow.desktop.session.enabled=true","msgflow.devflow.session.enabled=true","yun.oidc.issuer=https://identity.test",
                "yun.oidc.jwk-set-uri=https://identity.test/jwks","msgflow.desktop.oidc.client-id=msg-client","msgflow.desktop.oidc.client-secret=test-secret",
                "msgflow.desktop.oidc.redirect-uri=https://msgflow.test/login/oauth2/code/msgflow","msgflow.desktop.oidc.authorization-uri=https://identity.test/authorize",
                "msgflow.desktop.oidc.token-uri=https://identity.test/token","msgflow.desktop.oidc.scopes=openid,msgflow.read","spring.data.redis.host=redis.test",
                "msgflow.devflow.audience=devflow-api","msgflow.identity.introspection-uri=https://identity.test/introspect",
                "msgflow.identity.introspection-client-id=checker","msgflow.identity.introspection-client-secret=test-secret");
        runner.run(ctx->assertThat(ctx).hasFailed());
        runner.withPropertyValues("msgflow.devflow.oidc.client-id=dev-client","msgflow.devflow.oidc.client-secret=test-secret",
                "msgflow.devflow.oidc.redirect-uri=https://msgflow.test/oauth2/authorized/devflow","msgflow.devflow.oidc.scopes=openid,devflow.read")
            .run(ctx->{assertThat(ctx).hasNotFailed().hasSingleBean(DevFlowSessionCredentials.class);
                var registration=ctx.getBean(ClientRegistrationRepository.class).findByRegistrationId("devflow");
                assertEquals("dev-client",registration.getClientId());assertTrue(registration.getScopes().contains("openid"));});
        runner.withPropertyValues("msgflow.devflow.oidc.client-id=msg-client","msgflow.devflow.oidc.client-secret=test-secret",
                "msgflow.devflow.oidc.redirect-uri=https://msgflow.test/oauth2/authorized/devflow","msgflow.devflow.oidc.scopes=openid")
            .run(ctx->assertThat(ctx).hasFailed());
    }
    @Test void sessionModeCannotDisableBearerValidation() {
        var app=new MsgFlowApplication();
        assertThrows(IllegalStateException.class,()->app.assemblyStatus(new MockEnvironment().withProperty("msgflow.desktop.session.enabled","true").withProperty("yun.oidc.mode","resource-server")));
        assertThrows(IllegalStateException.class,()->app.assemblyStatus(new MockEnvironment().withProperty("yun.oidc.mode","client-and-resource-server")));
        assertThrows(IllegalStateException.class,()->app.assemblyStatus(new MockEnvironment().withProperty("msgflow.desktop.session.enabled","true").withProperty("yun.oidc.mode","client-and-resource-server")));
        assertNotNull(app.assemblyStatus(new MockEnvironment().withProperty("yun.oidc.mode","off")));
    }
}
