package com.yunect.msgflow.app;

import java.util.List;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.util.ClassUtils;

@SpringBootApplication
public class MsgFlowApplication {
    public static void main(String[] args) { SpringApplication.run(MsgFlowApplication.class, args); }

    @Bean
    AssemblyStatus assemblyStatus(Environment env) {
        boolean core = env.getProperty("msgflow.modules.core.enabled", Boolean.class, true);
        boolean notification = env.getProperty("msgflow.modules.notification.enabled", Boolean.class, false);
        boolean installed = ClassUtils.isPresent("com.yunect.msgflow.notification.NotificationPreview", getClass().getClassLoader());
        return new AssemblyStatus(ProductAssembly.plan(core, notification, installed));
    }

    record AssemblyStatus(List<String> enabledModules) { }
}
