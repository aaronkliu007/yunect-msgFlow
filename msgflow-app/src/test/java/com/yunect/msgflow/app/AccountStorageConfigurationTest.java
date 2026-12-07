package com.yunect.msgflow.app;

import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.assertj.core.api.Assertions.assertThat;

class AccountStorageConfigurationTest {
    private final ApplicationContextRunner runner=new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(AccountStorageAutoConfiguration.class,DataSourceAutoConfiguration.class))
        .withUserConfiguration(AccountManagementConfiguration.class)
        .withPropertyValues("msgflow.accounts.enabled=true","msgflow.accounts.storage.enabled=true",
            "spring.datasource.url=jdbc:mysql://127.0.0.1:3306/core", "spring.datasource.username=core_user", "spring.datasource.password=core-test",
            "msgflow.accounts.storage.url=jdbc:mysql://127.0.0.1:3306/accounts", "msgflow.accounts.storage.username=account_user", "msgflow.accounts.storage.password=account-test");
    @Test void createsSeparateLazyPoolsAndComposesWithAccountManagement() {
        runner.run(context->{assertThat(context).hasNotFailed().hasBean("dataSource").hasBean("accountDataSource");
            assertThat(context.getBean("accountDataSource")).isNotSameAs(context.getBean("dataSource"));
            assertThat(context.getBean(DataSource.class)).isSameAs(context.getBean("dataSource"));});
    }
    @Test void preservesExistingCorePool() {
        var core=new JdbcDataSource();
        runner.withBean("dataSource",DataSource.class,()->core,definition->definition.setPrimary(true))
            .run(context->{assertThat(context).hasNotFailed();assertThat(context.getBean("dataSource")).isSameAs(core);});
    }
    @Test void rejectsDisabledFeatureInvalidUrlAndReusedAccounts() {
        runner.withPropertyValues("msgflow.accounts.enabled=false").run(context->assertThat(context).hasFailed());
        runner.withPropertyValues("msgflow.accounts.storage.url=jdbc:h2:mem:unsafe").run(context->assertThat(context).hasFailed());
        runner.withPropertyValues("msgflow.accounts.storage.url=jdbc:mysql://user:secret@127.0.0.1/accounts").run(context->assertThat(context).hasFailed());
        runner.withPropertyValues("msgflow.accounts.storage.url=jdbc:mysql://127.0.0.1/accounts?%70assword=secret").run(context->assertThat(context).hasFailed());
        runner.withPropertyValues("msgflow.accounts.storage.username=CORE_USER").run(context->assertThat(context).hasFailed());
        runner.withInitializer(context->context.getEnvironment().getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource("untrimmed",java.util.Map.of("msgflow.accounts.storage.username"," account_user "))))
            .run(context->assertThat(context).hasFailed());
        runner.withPropertyValues("msgflow.workflow.storage.enabled=true","msgflow.workflow.storage.username=ACCOUNT_USER").run(context->assertThat(context).hasFailed());
        runner.withPropertyValues("msgflow.im.easemob.storage.enabled=true","msgflow.im.easemob.storage.username=ACCOUNT_USER").run(context->assertThat(context).hasFailed());
    }
    @Test void requiresEveryEnabledModuleAccountToBeExplicit() {
        runner.withPropertyValues("msgflow.workflow.storage.enabled=true").run(context->assertThat(context).hasFailed());
        runner.withPropertyValues("msgflow.im.easemob.storage.enabled=true").run(context->assertThat(context).hasFailed());
    }
    @Test void registersTheStorageConfigurationForNormalBootAssembly() throws Exception {
        var resources=getClass().getClassLoader().getResources("META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports");
        boolean found=false;
        while(resources.hasMoreElements())try(var in=resources.nextElement().openStream()) {
            if(new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).contains(AccountStorageAutoConfiguration.class.getName()))found=true;
        }
        assertThat(found).isTrue();
    }
    @Test @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named="msgflow.four-pool-test",matches="true")
    void composesWithWorkflowAndImWithoutReplacingTheirPools() throws Exception {
        Class<?> workflow=Class.forName("com.yunect.msgflow.workflow.WorkflowStorageAutoConfiguration");
        Class<?> im=Class.forName("com.yunect.msgflow.im.easemob.EasemobStorageAutoConfiguration");
        var combined=new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(workflow,im,AccountStorageAutoConfiguration.class,DataSourceAutoConfiguration.class))
            .withUserConfiguration(AccountManagementConfiguration.class)
            .withPropertyValues("msgflow.accounts.enabled=true","msgflow.accounts.storage.enabled=true",
                "spring.datasource.url=jdbc:mysql://127.0.0.1/core","spring.datasource.username=core","spring.datasource.password=core-test",
                "msgflow.accounts.storage.url=jdbc:mysql://127.0.0.1/accounts","msgflow.accounts.storage.username=accounts","msgflow.accounts.storage.password=account-test",
                "msgflow.workflow.storage.enabled=true","msgflow.workflow.storage.url=jdbc:mysql://127.0.0.1/workflow","msgflow.workflow.storage.username=workflow","msgflow.workflow.storage.password=workflow-test",
                "msgflow.im.easemob.enabled=true","msgflow.im.easemob.mapping.enabled=true","msgflow.im.easemob.storage.enabled=true",
                "msgflow.im.easemob.storage.url=jdbc:mysql://127.0.0.1/im","msgflow.im.easemob.storage.username=im","msgflow.im.easemob.storage.password=im-test");
        combined.run(context->{assertThat(context).hasNotFailed().hasBean("dataSource").hasBean("accountDataSource").hasBean("workflowDataSource").hasBean("easemobDataSource");
            assertThat(java.util.Set.of(context.getBean("dataSource"),context.getBean("accountDataSource"),context.getBean("workflowDataSource"),context.getBean("easemobDataSource"))).hasSize(4);});
        combined.withPropertyValues("msgflow.im.easemob.storage.username=accounts").run(context->assertThat(context).hasFailed());
    }
}
