package com.yunect.msgflow.im.easemob;

import com.yunect.msgflow.workflow.WorkflowStorageAutoConfiguration;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.assertj.core.api.Assertions.assertThat;

class EasemobStorageConfigurationTest {
    private final ApplicationContextRunner runner=new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(
        WorkflowStorageAutoConfiguration.class,EasemobStorageAutoConfiguration.class,DataSourceAutoConfiguration.class))
        .withPropertyValues("msgflow.im.easemob.storage.enabled=true","msgflow.im.easemob.enabled=true","msgflow.im.easemob.mapping.enabled=true",
            "spring.datasource.url=jdbc:h2:mem:core_im", "spring.datasource.username=core_user", "spring.datasource.password=",
            "msgflow.im.easemob.storage.url=jdbc:h2:mem:im_storage", "msgflow.im.easemob.storage.username=im_user", "msgflow.im.easemob.storage.password=");
    @Test void createsDistinctCoreAndImPoolsWithoutConnectingAtStartup(){
        runner.run(context->{assertThat(context).hasNotFailed();assertThat(context).hasBean("dataSource").hasBean("easemobDataSource");
            assertThat(context.getBean("dataSource",DataSource.class)).isNotSameAs(context.getBean("easemobDataSource",DataSource.class));
            assertThat(context.getBean(DataSource.class)).isSameAs(context.getBean("dataSource"));});
    }
    @Test void composesWithWorkflowWithoutReplacingItsCorePool(){
        runner.withPropertyValues("msgflow.workflow.storage.enabled=true","msgflow.workflow.storage.url=jdbc:h2:mem:wf_im",
            "msgflow.workflow.storage.username=workflow_user","msgflow.workflow.storage.password=")
            .run(context->{assertThat(context).hasNotFailed().hasBean("dataSource").hasBean("workflowDataSource").hasBean("easemobDataSource");
                assertThat(context.getBean("workflowDataSource")).isNotSameAs(context.getBean("easemobDataSource"));});
    }
    @Test void rejectsMissingOrReusedModuleAccountsAndDisabledMapping(){
        runner.withPropertyValues("msgflow.im.easemob.storage.username=CORE_USER").run(context->assertThat(context).hasFailed());
        runner.withPropertyValues("msgflow.im.easemob.storage.username= ").run(context->assertThat(context).hasFailed());
        runner.withPropertyValues("msgflow.im.easemob.mapping.enabled=false").run(context->assertThat(context).hasFailed());
        runner.withPropertyValues("msgflow.workflow.storage.enabled=true","msgflow.workflow.storage.url=jdbc:h2:mem:wf_im",
            "msgflow.workflow.storage.username=im_user","msgflow.workflow.storage.password=").run(context->assertThat(context).hasFailed());
    }
}
