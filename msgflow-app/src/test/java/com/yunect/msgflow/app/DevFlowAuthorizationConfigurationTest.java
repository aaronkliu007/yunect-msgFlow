package com.yunect.msgflow.app;

import com.yunect.msgflow.workflow.api.WorkItemAuthorization;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.yunect.foundation.oidc.TrustedOidcTransport;
import org.springframework.web.client.RestTemplate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class DevFlowAuthorizationConfigurationTest {
    @Test void disabledByDefaultAndEnabledRequiresSessionAndExplicitEndpoints() {
        var identity=mock(TrustedOidcTransport.class);when(identity.restTemplate()).thenReturn(new RestTemplate());
        var runner=new ApplicationContextRunner().withUserConfiguration(DevFlowAuthorizationConfiguration.class)
            .withBean(TrustedOidcTransport.class,()->identity);
        runner.run(ctx->assertThat(ctx).doesNotHaveBean(WorkItemAuthorization.class));
        runner.withPropertyValues("msgflow.devflow.authorization.enabled=true").run(ctx->assertThat(ctx).hasFailed());
        var configured=runner.withPropertyValues("msgflow.devflow.authorization.enabled=true",
            "yun.oidc.issuer=https://identity.example.test", "msgflow.devflow.audience=devflow-api",
            "yun.oidc.jwk-set-uri=https://identity.example.test/jwks", "msgflow.identity.introspection-uri=https://identity.example.test/introspect",
            "msgflow.identity.introspection-client-id=client", "msgflow.identity.introspection-client-secret=secret",
            "msgflow.devflow.origin=https://devflow.example.test");
        configured.run(ctx->assertThat(ctx).hasFailed());
        configured.withBean(DevFlowSessionCredentials.class,()->()->null)
            .run(ctx->assertThat(ctx).hasSingleBean(WorkItemAuthorization.class));
        configured.withPropertyValues("msgflow.devflow.origin=http://devflow.example.test")
            .withBean(DevFlowSessionCredentials.class,()->()->null).run(ctx->assertThat(ctx).hasFailed());
    }
}
