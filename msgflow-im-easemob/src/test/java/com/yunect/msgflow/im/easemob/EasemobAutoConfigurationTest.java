package com.yunect.msgflow.im.easemob;

import com.yunect.msgflow.im.RefreshSignalTransport;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import com.yunect.msgflow.core.api.EmployeeDirectory;
import com.yunect.msgflow.im.api.ImUserCredentials;
import com.yunect.msgflow.im.RefreshDeliveryAutoConfiguration;
import com.yunect.msgflow.im.RefreshDispatcher;
import com.yunect.msgflow.core.api.MessageRefreshQueue;
import com.yunect.msgflow.workflow.WorkflowStorageAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;

class EasemobAutoConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(EasemobAutoConfiguration.class));
    private final String[] settings = {"msgflow.im.easemob.enabled=true", "msgflow.modules.im-delivery.enabled=true",
        "msgflow.im.easemob.origin=https://example.com", "msgflow.im.easemob.org=testorg", "msgflow.im.easemob.app=testapp",
        "msgflow.im.easemob.client-id=testid", "msgflow.im.easemob.client-secret=testsecret", "msgflow.im.easemob.system-user=system"};

    @Test void disabledByDefault() {
        runner.run(context -> assertThat(context).doesNotHaveBean(RefreshSignalTransport.class));
    }
    @Test void requiresConfigurationAndProductOwnedMapping() {
        runner.withPropertyValues("msgflow.im.easemob.enabled=true").run(context -> assertThat(context).hasFailed());
        runner.withPropertyValues(settings).run(context -> assertThat(context).hasFailed());
    }
    @Test void createsAdapterOnlyWhenDependenciesAreExplicit() {
        runner.withPropertyValues(settings).withBean(EasemobAccountMapping.class, () -> identity -> Optional.of("testuser"))
            .run(context -> assertThat(context).hasSingleBean(RefreshSignalTransport.class));
    }
    @Test void cannotEnableProviderWithoutDeliveryModule() {
        runner.withPropertyValues(settings).withPropertyValues("msgflow.modules.im-delivery.enabled=false")
            .withBean(EasemobAccountMapping.class, () -> identity -> Optional.of("testuser"))
            .run(context -> assertThat(context).hasFailed());
    }
    @Test void jdbcMappingNeedsAnIsolatedDataSourceAndEmployeeDirectory() {
        var configured=runner.withPropertyValues(settings).withPropertyValues("msgflow.im.easemob.mapping.enabled=true");
        configured.run(context->assertThat(context).hasFailed());
        var source=new JdbcDataSource();
        configured.withBean("easemobDataSource",DataSource.class,()->source)
            .withBean("dataSource",DataSource.class,()->source)
            .withBean(EmployeeDirectory.class,()->mock(EmployeeDirectory.class))
            .run(context->assertThat(context).hasFailed());
        configured.withBean("easemobDataSource",DataSource.class,()->source)
            .withBean("accountDataSource",DataSource.class,()->source)
            .withBean("dataSource",DataSource.class,JdbcDataSource::new)
            .withBean(EmployeeDirectory.class,()->mock(EmployeeDirectory.class))
            .run(context->assertThat(context).hasFailed());
        configured.withBean("easemobDataSource",DataSource.class,JdbcDataSource::new)
            .withBean("dataSource",DataSource.class,JdbcDataSource::new)
            .withBean(EmployeeDirectory.class,()->mock(EmployeeDirectory.class))
            .run(context->{assertThat(context).hasSingleBean(EasemobAccountMapping.class);assertThat(context).doesNotHaveBean(ImUserCredentials.class);});
        configured.withPropertyValues("msgflow.im.credentials.enabled=true")
            .withBean("easemobDataSource",DataSource.class,JdbcDataSource::new)
            .withBean("dataSource",DataSource.class,JdbcDataSource::new)
            .withBean(EmployeeDirectory.class,()->mock(EmployeeDirectory.class))
            .run(context->assertThat(context).hasSingleBean(ImUserCredentials.class));
    }
    @Test void providerDeliveryAndThreeIsolatedPoolsComposeTogether() {
        new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(WorkflowStorageAutoConfiguration.class,
            EasemobStorageAutoConfiguration.class,EasemobAutoConfiguration.class,RefreshDeliveryAutoConfiguration.class,DataSourceAutoConfiguration.class))
            .withPropertyValues(settings).withPropertyValues("msgflow.im.easemob.mapping.enabled=true","msgflow.im.credentials.enabled=true",
                "msgflow.im.easemob.storage.enabled=true","spring.datasource.url=jdbc:h2:mem:core_compose","spring.datasource.username=core","spring.datasource.password=",
                "msgflow.im.easemob.storage.url=jdbc:h2:mem:im_compose","msgflow.im.easemob.storage.username=im","msgflow.im.easemob.storage.password=",
                "msgflow.workflow.storage.enabled=true","msgflow.workflow.storage.url=jdbc:h2:mem:workflow_compose",
                "msgflow.workflow.storage.username=workflow","msgflow.workflow.storage.password=")
            .withBean(EmployeeDirectory.class,()->mock(EmployeeDirectory.class)).withBean(MessageRefreshQueue.class,()->mock(MessageRefreshQueue.class))
            .run(context->{assertThat(context).hasNotFailed().hasSingleBean(ImUserCredentials.class).hasSingleBean(RefreshDispatcher.class)
                .hasBean("dataSource").hasBean("workflowDataSource").hasBean("easemobDataSource");});
    }
}
