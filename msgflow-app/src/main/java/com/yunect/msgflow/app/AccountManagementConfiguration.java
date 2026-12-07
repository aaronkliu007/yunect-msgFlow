package com.yunect.msgflow.app;

import com.yunect.msgflow.identity.AccountManagementService;
import com.yunect.msgflow.identity.JdbcAccountAdministrators;
import com.yunect.msgflow.identity.JdbcCredentialRepository;
import com.yunect.msgflow.identity.api.AccountManagement;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.yunect.foundation.security.Pbkdf2PasswordHasher;

/** 数据源由部署显式提供；不创建账号或执行迁移。 */
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(prefix="msgflow.accounts",name="enabled",havingValue="true")
class AccountManagementConfiguration {
    @Bean JdbcCredentialRepository accountCredentialRepository(@Qualifier("accountDataSource") DataSource source, ApplicationContext context) {
        for(String name:new String[]{"dataSource","workflowDataSource","easemobDataSource"})
            if(context.containsBean(name) && context.getBean(name)==source)
                throw new IllegalStateException("Account data source must be separate from other modules");
        return new JdbcCredentialRepository(source);
    }
    @Bean JdbcAccountAdministrators accountAdministrators(@Qualifier("accountDataSource") DataSource source) { return new JdbcAccountAdministrators(source); }
    @Bean AccountManagementService accountManagement(JdbcCredentialRepository repository,JdbcAccountAdministrators administrators) {
        return new AccountManagementService(repository,new Pbkdf2PasswordHasher(),administrators);
    }
}
