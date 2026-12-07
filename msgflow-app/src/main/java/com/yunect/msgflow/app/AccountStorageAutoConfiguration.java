package com.yunect.msgflow.app;

import com.zaxxer.hikari.HikariDataSource;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.yunect.foundation.jdbc.NamedDataSourceFactory;

/** 仅组合 Foundation 连接池，不创建数据库、用户或表。 */
@AutoConfiguration(afterName={"com.yunect.msgflow.workflow.WorkflowStorageAutoConfiguration","com.yunect.msgflow.im.easemob.EasemobStorageAutoConfiguration"},before=DataSourceAutoConfiguration.class)
@ConditionalOnProperty(prefix="msgflow.accounts.storage",name="enabled",havingValue="true")
public class AccountStorageAutoConfiguration {
    @Bean(name="dataSource",destroyMethod="close") @Primary @ConditionalOnMissingBean(name="dataSource")
    HikariDataSource coreDataSource(Environment environment) {
        verify(environment);
        return NamedDataSourceFactory.create(environment.getRequiredProperty("spring.datasource.url"),environment.getRequiredProperty("spring.datasource.username"),
            environment.getRequiredProperty("spring.datasource.password"),environment.getProperty("spring.datasource.hikari.maximum-pool-size",Integer.class,10));
    }
    @Bean(name="accountDataSource",destroyMethod="close")
    HikariDataSource accountDataSource(Environment environment) {
        verify(environment);
        return NamedDataSourceFactory.create(environment.getRequiredProperty("msgflow.accounts.storage.url"),environment.getRequiredProperty("msgflow.accounts.storage.username"),
            environment.getRequiredProperty("msgflow.accounts.storage.password"),environment.getProperty("msgflow.accounts.storage.maximum-pool-size",Integer.class,5));
    }
    private void verify(Environment environment) {
        if(!environment.getProperty("msgflow.accounts.enabled",Boolean.class,false))throw new IllegalStateException("Account storage requires account management");
        String account=account(environment.getRequiredProperty("msgflow.accounts.storage.username"));
        String core=account(environment.getRequiredProperty("spring.datasource.username"));
        if(account.equalsIgnoreCase(core))throw new IllegalStateException("Account and core database users must be distinct");
        if(environment.getProperty("msgflow.workflow.storage.enabled",Boolean.class,false)
                &&account.equalsIgnoreCase(account(environment.getRequiredProperty("msgflow.workflow.storage.username"))))
            throw new IllegalStateException("Account and workflow database users must be distinct");
        if(environment.getProperty("msgflow.im.easemob.storage.enabled",Boolean.class,false)
                &&account.equalsIgnoreCase(account(environment.getRequiredProperty("msgflow.im.easemob.storage.username"))))
            throw new IllegalStateException("Account and IM database users must be distinct");
        mysqlUrl(environment.getRequiredProperty("msgflow.accounts.storage.url"));
        if(environment.getRequiredProperty("msgflow.accounts.storage.password").isBlank())throw new IllegalStateException("Account database password is required");
    }
    private String account(String value) {
        if(value.isBlank()||!value.equals(value.strip())||value.chars().anyMatch(Character::isISOControl))throw new IllegalStateException("Invalid database user");
        return value;
    }
    private void mysqlUrl(String value) {
        try {
            if(!value.startsWith("jdbc:mysql://"))throw new IllegalArgumentException();
            var uri=URI.create(value.substring(5));
            if(uri.getHost()==null||uri.getRawUserInfo()!=null||uri.getRawFragment()!=null)throw new IllegalArgumentException();
            if(uri.getRawQuery()!=null)for(String part:uri.getRawQuery().split("&")) {
                String key=URLDecoder.decode(part.split("=",2)[0],StandardCharsets.UTF_8);
                if(key.equalsIgnoreCase("user")||key.equalsIgnoreCase("username")||key.equalsIgnoreCase("password"))throw new IllegalArgumentException();
            }
        }catch(RuntimeException invalid){throw new IllegalStateException("Invalid account MySQL URL");}
    }
}
