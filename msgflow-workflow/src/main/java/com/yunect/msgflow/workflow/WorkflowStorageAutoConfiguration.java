package com.yunect.msgflow.workflow;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.yunect.foundation.jdbc.NamedDataSourceFactory;

/** 显式配置各模块的数据源；不创建数据库、表或账号。 */
@AutoConfiguration(before=DataSourceAutoConfiguration.class)
@ConditionalOnProperty(prefix="msgflow.workflow.storage",name="enabled",havingValue="true")
public class WorkflowStorageAutoConfiguration {
    @Bean(name="dataSource",destroyMethod="close") @Primary
    HikariDataSource coreDataSource(Environment env) {
        verifyAccounts(env);
        return NamedDataSourceFactory.create(env.getRequiredProperty("spring.datasource.url"),
            env.getRequiredProperty("spring.datasource.username"),env.getRequiredProperty("spring.datasource.password"),
            env.getProperty("spring.datasource.hikari.maximum-pool-size",Integer.class,10));
    }
    @Bean(name="workflowDataSource",destroyMethod="close")
    HikariDataSource workflowDataSource(Environment env) {
        verifyAccounts(env);
        return NamedDataSourceFactory.create(env.getRequiredProperty("msgflow.workflow.storage.url"),
            env.getRequiredProperty("msgflow.workflow.storage.username"),env.getRequiredProperty("msgflow.workflow.storage.password"),
            env.getProperty("msgflow.workflow.storage.maximum-pool-size",Integer.class,10));
    }
    private void verifyAccounts(Environment env) {
        String core=env.getRequiredProperty("spring.datasource.username"),workflow=env.getRequiredProperty("msgflow.workflow.storage.username");
        if(core.isBlank()||workflow.isBlank()||core.equalsIgnoreCase(workflow))throw new IllegalStateException("Core and workflow database accounts must be distinct");
    }
}
