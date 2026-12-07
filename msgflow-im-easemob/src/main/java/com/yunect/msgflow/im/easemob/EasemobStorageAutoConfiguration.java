package com.yunect.msgflow.im.easemob;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.yunect.foundation.jdbc.NamedDataSourceFactory;

/** 通过 Foundation 创建模块独立数据源；不创建库、用户或表。 */
@AutoConfiguration(afterName="com.yunect.msgflow.workflow.WorkflowStorageAutoConfiguration",before=DataSourceAutoConfiguration.class)
@ConditionalOnProperty(prefix="msgflow.im.easemob.storage",name="enabled",havingValue="true")
public class EasemobStorageAutoConfiguration {
    @Bean(name="dataSource",destroyMethod="close") @Primary @ConditionalOnMissingBean(name="dataSource")
    HikariDataSource coreDataSource(Environment env){
        verify(env);
        return NamedDataSourceFactory.create(env.getRequiredProperty("spring.datasource.url"),env.getRequiredProperty("spring.datasource.username"),
            env.getRequiredProperty("spring.datasource.password"),env.getProperty("spring.datasource.hikari.maximum-pool-size",Integer.class,10));
    }
    @Bean(name="easemobDataSource",destroyMethod="close")
    HikariDataSource easemobDataSource(Environment env){
        verify(env);
        return NamedDataSourceFactory.create(env.getRequiredProperty("msgflow.im.easemob.storage.url"),
            env.getRequiredProperty("msgflow.im.easemob.storage.username"),env.getRequiredProperty("msgflow.im.easemob.storage.password"),
            env.getProperty("msgflow.im.easemob.storage.maximum-pool-size",Integer.class,5));
    }
    private void verify(Environment env){
        if(!env.getProperty("msgflow.im.easemob.enabled",Boolean.class,false)||!env.getProperty("msgflow.im.easemob.mapping.enabled",Boolean.class,false))
            throw new IllegalStateException("IM storage requires enabled provider and mapping");
        String core=account(env.getRequiredProperty("spring.datasource.username")),im=account(env.getRequiredProperty("msgflow.im.easemob.storage.username"));
        if(core.equalsIgnoreCase(im))throw new IllegalStateException("Core and IM database accounts must be distinct");
        if(env.getProperty("msgflow.workflow.storage.enabled",Boolean.class,false)){
            String workflow=account(env.getRequiredProperty("msgflow.workflow.storage.username"));
            if(workflow.equalsIgnoreCase(im))throw new IllegalStateException("Workflow and IM database accounts must be distinct");
        }
    }
    private String account(String value){if(value.isBlank()||!value.equals(value.strip()))throw new IllegalStateException("Invalid database account");return value;}
}
