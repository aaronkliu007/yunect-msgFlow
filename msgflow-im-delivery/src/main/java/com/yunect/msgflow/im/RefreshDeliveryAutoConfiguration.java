package com.yunect.msgflow.im;

import com.yunect.msgflow.core.api.MessageRefreshQueue;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import java.time.Duration;

/** 显式启用且缺少核心队列或供应商实现时拒绝启动。 */
@AutoConfiguration
@ConditionalOnProperty(prefix="msgflow.modules.im-delivery",name="enabled",havingValue="true")
public class RefreshDeliveryAutoConfiguration {
    @Bean RefreshDispatcher refreshDispatcher(MessageRefreshQueue queue,RefreshSignalTransport transport){return new RefreshDispatcher(queue,transport);}

    @Configuration(proxyBeanMethods=false)
    @ConditionalOnProperty(prefix="msgflow.im.polling",name="enabled",havingValue="true")
    static class PollingConfiguration {
        @Bean(destroyMethod="close") PollingScheduler refreshPollingScheduler() {return new PollingScheduler();}
        @Bean RefreshPolling refreshPolling(RefreshDispatcher dispatcher,PollingScheduler scheduler,Environment env) {
            long delay=env.getProperty("msgflow.im.polling.delay-ms",Long.class,1000L);
            int batch=env.getProperty("msgflow.im.polling.batch-size",Integer.class,10);
            return new RefreshPolling(dispatcher,scheduler.value,Duration.ofMillis(delay),batch);
        }
    }
    static final class PollingScheduler implements AutoCloseable {
        final ThreadPoolTaskScheduler value=new ThreadPoolTaskScheduler();
        PollingScheduler() {
            value.setPoolSize(1);value.setThreadNamePrefix("msgflow-refresh-");
            value.setWaitForTasksToCompleteOnShutdown(true);value.setAwaitTerminationSeconds(35);
            value.initialize();
        }
        @Override public void close(){value.shutdown();}
    }
}
