package com.yunect.msgflow.workflow;

import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.assertj.core.api.Assertions.assertThat;

class WorkflowStorageConfigurationTest {
    private final ApplicationContextRunner runner=new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(WorkflowStorageAutoConfiguration.class,DataSourceAutoConfiguration.class))
        .withPropertyValues("msgflow.workflow.storage.enabled=true", "spring.datasource.url=jdbc:h2:mem:core_storage", "spring.datasource.username=core_user", "spring.datasource.password=",
            "msgflow.workflow.storage.url=jdbc:h2:mem:workflow_storage", "msgflow.workflow.storage.username=workflow_user", "msgflow.workflow.storage.password=");
    @Test void configuresTwoDistinctPoolsWithExplicitModuleAccounts() {
        runner.run(context->{
            assertThat(context).hasNotFailed();assertThat(context).hasBean("dataSource").hasBean("workflowDataSource");
            assertThat(context.getBean("dataSource",DataSource.class)).isNotSameAs(context.getBean("workflowDataSource",DataSource.class));
            try(var c=context.getBean("dataSource",DataSource.class).getConnection();var w=context.getBean("workflowDataSource",DataSource.class).getConnection()){
                assertThat(c.isValid(2)).isTrue();assertThat(w.isValid(2)).isTrue();
            } catch(Exception failure){throw new AssertionError(failure);}
        });
    }
    @Test void rejectsMissingConfigurationAndSharedAccounts() {
        runner.withPropertyValues("msgflow.workflow.storage.username=core_user").run(context->assertThat(context).hasFailed());
        runner.withPropertyValues("msgflow.workflow.storage.url=").run(context->assertThat(context).hasFailed());
    }
}
