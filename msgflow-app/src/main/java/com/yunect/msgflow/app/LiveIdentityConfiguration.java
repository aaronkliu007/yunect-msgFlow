package com.yunect.msgflow.app;

import java.net.URI;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.yunect.foundation.oidc.OidcLiveIntrospection;
import org.yunect.foundation.oidc.TrustedOidcTransport;

/** Product composition; protocol validation and network transport come from Foundation. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="msgflow.legacy-identity.enabled",havingValue="true")
class LiveIdentityConfiguration {
    @Bean @Primary
    JwtDecoder activeIdentityTokenDecoder(@Qualifier("foundationOidcJwtDecoder") JwtDecoder local,
            TrustedOidcTransport transport, Environment environment) {
        return OidcLiveIntrospection.decoder(local,
                URI.create(environment.getRequiredProperty("msgflow.identity.introspection-uri")),
                environment.getRequiredProperty("msgflow.identity.introspection-client-id"),
                environment.getRequiredProperty("msgflow.identity.introspection-client-secret"), transport.restTemplate());
    }
}
