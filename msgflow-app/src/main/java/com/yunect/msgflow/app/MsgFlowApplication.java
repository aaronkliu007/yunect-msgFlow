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
        String mode = env.getProperty("yun.oidc.mode", "off");
        if (!"off".equals(mode) || env.getProperty("msgflow.desktop.session.enabled", Boolean.class, false)
                || env.getProperty("msgflow.accounts.internal.enabled", Boolean.class, false)) {
            throw new IllegalStateException("msgFlow uses its own login; external Identity login is disabled");
        }
        boolean core = env.getProperty("msgflow.modules.core.enabled", Boolean.class, true);
        boolean notification = env.getProperty("msgflow.modules.notification.enabled", Boolean.class, false);
        boolean installed = ClassUtils.isPresent("com.yunect.msgflow.notification.NotificationPreview", getClass().getClassLoader());
        boolean workflow = env.getProperty("msgflow.modules.workflow.enabled", Boolean.class, false);
        boolean workflowInstalled = ClassUtils.isPresent("com.yunect.msgflow.workflow.DiscussionDraftService", getClass().getClassLoader());
        boolean imEnabled=env.getProperty("msgflow.modules.im-delivery.enabled",Boolean.class,false);
        boolean imInstalled=ClassUtils.isPresent("com.yunect.msgflow.im.RefreshDispatcher",getClass().getClassLoader());
        boolean pollingEnabled=env.getProperty("msgflow.im.polling.enabled",Boolean.class,false);
        if(pollingEnabled && (!imEnabled || !imInstalled)) throw new IllegalStateException("IM polling requires the installed and enabled delivery module");
        boolean easemobEnabled=env.getProperty("msgflow.im.easemob.enabled",Boolean.class,false);
        boolean easemobInstalled=ClassUtils.isPresent("com.yunect.msgflow.im.easemob.EasemobSignalTransport",getClass().getClassLoader());
        if(easemobEnabled && (!imEnabled || !easemobInstalled)) throw new IllegalStateException("Easemob requires the installed and enabled IM delivery module");
        return new AssemblyStatus(ProductAssembly.plan(core, notification, installed, workflow, workflowInstalled,imEnabled,imInstalled));
    }

    record AssemblyStatus(List<String> enabledModules) { }
}
