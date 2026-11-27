package com.yunect.msgflow.notification;

import com.yunect.msgflow.core.api.MessageAccess;
import com.yunect.msgflow.notification.api.MessageNoticePreview;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/** Installing the JAR does not enable the module; authorization is mandatory when enabled. */
@AutoConfiguration
@ConditionalOnProperty(prefix = "msgflow.modules.notification", name = "enabled", havingValue = "true")
public class NotificationAutoConfiguration {
    @Bean
    MessageNoticePreview messageNoticePreview(MessageAccess access) {
        return new NotificationPreview(access);
    }
}
