package com.yunect.msgflow.notification;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.MessageAccess;
import com.yunect.msgflow.notification.api.MessageNoticePreview;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.assertj.core.api.Assertions.assertThat;

class NotificationAutoConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(NotificationAutoConfiguration.class));

    @Test void disabledByDefaultEvenWhenInstalled() {
        runner.run(context -> assertThat(context).doesNotHaveBean(MessageNoticePreview.class));
    }
    @Test void enabledModuleRequiresAnAuthoritativeCorePermissionPort() {
        runner.withPropertyValues("msgflow.modules.notification.enabled=true")
                .run(context -> assertThat(context).hasFailed());
    }
    @Test void enabledModuleUsesTheProvidedCorePermissionPort() {
        runner.withPropertyValues("msgflow.modules.notification.enabled=true")
                .withBean(MessageAccess.class, () -> (subject, conversation, message) -> java.util.Optional.empty())
                .run(context -> {
                    assertThat(context).hasSingleBean(MessageNoticePreview.class);
                    assertThat(context.getBean(MessageNoticePreview.class).preview(identity("u"), "c", "m")).isEmpty();
                });
    }
    private static ChatIdentity identity(String subject) { return new ChatIdentity("https://identity.example.test", "tenant-a", subject); }
}
