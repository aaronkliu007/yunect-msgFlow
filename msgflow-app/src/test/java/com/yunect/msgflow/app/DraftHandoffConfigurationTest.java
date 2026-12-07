package com.yunect.msgflow.app;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.assertj.core.api.Assertions.assertThat;

class DraftHandoffConfigurationTest {
    private final ApplicationContextRunner runner=new ApplicationContextRunner().withUserConfiguration(DraftHandoffConfiguration.class);
    @Test void requiresSafeExplicitWebOriginOnlyWhenEnabled(){
        runner.run(context->assertThat(context).doesNotHaveBean(DraftHandoffLink.class));
        runner.withPropertyValues("msgflow.modules.workflow.handoff.enabled=true").run(context->assertThat(context).hasFailed());
        runner.withPropertyValues("msgflow.modules.workflow.handoff.enabled=true","msgflow.devflow.web-origin=http://devflow.example.test").run(context->assertThat(context).hasFailed());
        runner.withPropertyValues("msgflow.modules.workflow.handoff.enabled=true","msgflow.devflow.web-origin=https://devflow.example.test").run(context->assertThat(context).hasSingleBean(DraftHandoffLink.class));
    }
}
