package com.yunect.msgflow.app;

import com.yunect.msgflow.workflow.api.WorkItemAuthorization;
import java.io.IOException;
import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.yunect.foundation.oidc.TrustedOidcTransport;

/** Explicit composition; does not create or fall back to a shared service credential. */
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(prefix="msgflow.devflow.authorization",name="enabled",havingValue="true")
class DevFlowAuthorizationConfiguration {
    @Bean(destroyMethod="close") DevFlowNetwork devFlowNetwork(Environment env) {
        var origin=URI.create(env.getRequiredProperty("msgflow.devflow.origin"));
        String configured=env.getProperty("msgflow.devflow.networks","");
        List<String> networks=configured.isBlank()?List.of():Arrays.stream(configured.split(",",-1)).map(String::strip).toList();
        return new DevFlowNetwork(new TrustedOidcTransport(Map.of(origin,networks),Map.of()));
    }
    @Bean DevFlowWorkItemAuthorization devFlowWorkItemAuthorization(Environment env, TrustedOidcTransport identity,
            DevFlowNetwork network, DevFlowSessionCredentials credentials) {
        return new DevFlowWorkItemAuthorization(URI.create(env.getRequiredProperty("yun.oidc.issuer")),
            env.getRequiredProperty("msgflow.devflow.audience"),URI.create(env.getRequiredProperty("yun.oidc.jwk-set-uri")),
            URI.create(env.getRequiredProperty("msgflow.identity.introspection-uri")),env.getRequiredProperty("msgflow.identity.introspection-client-id"),
            env.getRequiredProperty("msgflow.identity.introspection-client-secret"),identity,URI.create(env.getRequiredProperty("msgflow.devflow.origin")),
            network.transport,credentials::currentToken);
    }
    static final class DevFlowNetwork implements AutoCloseable {
        final TrustedOidcTransport transport;
        DevFlowNetwork(TrustedOidcTransport transport){this.transport=transport;}
        @Override public void close() throws IOException {transport.close();}
    }
}
