package com.yunect.msgflow.im;

import com.yunect.msgflow.core.api.MessageRefreshQueue;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RefreshDeliveryAutoConfigurationTest {
    private final ApplicationContextRunner runner=new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(RefreshDeliveryAutoConfiguration.class));
    @Test void installedModuleIsDisabledUnlessExplicitlyEnabled(){runner.run(context->assertThat(context).doesNotHaveBean(RefreshDispatcher.class));}
    @Test void enabledModuleRequiresCoreAndTransport(){
        runner.withPropertyValues("msgflow.modules.im-delivery.enabled=true").run(context->assertThat(context).hasFailed());
        runner.withPropertyValues("msgflow.modules.im-delivery.enabled=true").withBean(MessageRefreshQueue.class,()->mock(MessageRefreshQueue.class)).run(context->assertThat(context).hasFailed());
    }
    @Test void enabledModuleUsesExplicitInterfaces(){
        runner.withPropertyValues("msgflow.modules.im-delivery.enabled=true").withBean(MessageRefreshQueue.class,()->mock(MessageRefreshQueue.class)).withBean(RefreshSignalTransport.class,()->mock(RefreshSignalTransport.class))
            .run(context->assertThat(context).hasSingleBean(RefreshDispatcher.class));
    }
    @Test void pollingIsOptInAndUsesARealScheduler(){
        var queue=mock(MessageRefreshQueue.class);var tick=new CountDownLatch(1);
        when(queue.claim()).thenAnswer(invocation->{tick.countDown();return Optional.empty();});
        var configured=runner.withPropertyValues("msgflow.modules.im-delivery.enabled=true")
            .withBean(MessageRefreshQueue.class,()->queue).withBean(RefreshSignalTransport.class,()->mock(RefreshSignalTransport.class));
        configured.run(context->assertThat(context).doesNotHaveBean(RefreshPolling.class));
        configured.withPropertyValues("msgflow.im.polling.enabled=true","msgflow.im.polling.delay-ms=100").run(context->{
            assertThat(context).hasSingleBean(RefreshPolling.class);
            try {assertThat(tick.await(3,TimeUnit.SECONDS)).isTrue();}
            catch(InterruptedException failure){Thread.currentThread().interrupt();throw new AssertionError(failure);}
        });
    }
    @Test void pollingRejectsInvalidBoundsAtStartup(){
        runner.withPropertyValues("msgflow.modules.im-delivery.enabled=true","msgflow.im.polling.enabled=true","msgflow.im.polling.batch-size=101")
            .withBean(MessageRefreshQueue.class,()->mock(MessageRefreshQueue.class)).withBean(RefreshSignalTransport.class,()->mock(RefreshSignalTransport.class))
            .run(context->assertThat(context).hasFailed());
    }
}
