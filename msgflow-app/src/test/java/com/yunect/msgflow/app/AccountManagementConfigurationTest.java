package com.yunect.msgflow.app;

import com.yunect.msgflow.identity.api.AccountManagement;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.assertj.core.api.Assertions.assertThat;

class AccountManagementConfigurationTest {
    private final ApplicationContextRunner runner=new ApplicationContextRunner().withUserConfiguration(AccountManagementConfiguration.class);
    @Test void disabledByDefaultAndMissingDataSourceFailsClosed() {
        runner.run(context -> assertThat(context).doesNotHaveBean(AccountManagement.class));
        runner.withPropertyValues("msgflow.accounts.enabled=true").run(context -> assertThat(context).hasFailed());
    }
    @Test void rejectsSharingTheCorePool() {
        var shared=new JdbcDataSource();
        for(String name:new String[]{"dataSource","workflowDataSource","easemobDataSource"})
            runner.withPropertyValues("msgflow.accounts.enabled=true")
                    .withBean(name,DataSource.class,()->shared)
                    .withBean("accountDataSource",DataSource.class,()->shared)
                    .run(context -> assertThat(context).hasFailed());
    }
    @Test void acceptsAnExplicitDistinctPoolWithoutCreatingTables() {
        var core=new JdbcDataSource();var accounts=new JdbcDataSource();
        runner.withPropertyValues("msgflow.accounts.enabled=true")
                .withBean("dataSource",DataSource.class,()->core)
                .withBean("accountDataSource",DataSource.class,()->accounts)
                .run(context -> {assertThat(context).hasNotFailed();assertThat(context).hasSingleBean(AccountManagement.class);});
    }
}
