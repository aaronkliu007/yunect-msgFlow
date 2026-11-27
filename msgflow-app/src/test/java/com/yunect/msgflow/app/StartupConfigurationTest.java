package com.yunect.msgflow.app;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.assertj.core.api.Assertions.assertThat;

class StartupConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(MsgFlowApplication.class);

    @Test void applicationStartsWithRequiredCoreAndNoOptionalModule() {
        runner.run(context -> assertThat(context).hasSingleBean(MsgFlowApplication.AssemblyStatus.class));
    }

    @Test void applicationRejectsDisablingTheCore() {
        runner.withPropertyValues("msgflow.modules.core.enabled=false").run(context -> assertThat(context).hasFailed());
    }

    @Test void applicationCannotEnableNotificationWithoutItsImplementationOrAuthorization() {
        runner.withPropertyValues("msgflow.modules.notification.enabled=true").run(context -> assertThat(context).hasFailed());
    }
}
