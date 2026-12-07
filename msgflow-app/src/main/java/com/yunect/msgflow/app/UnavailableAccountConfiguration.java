package com.yunect.msgflow.app;

import com.yunect.msgflow.identity.api.AccountAuthentication;
import com.yunect.msgflow.identity.api.AccountSessionState;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 未配置账号存储时拒绝登录，不创建测试账号或模拟登录。 */
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(prefix="msgflow.accounts",name="enabled",havingValue="false",matchIfMissing=true)
class UnavailableAccountConfiguration {
    @Bean AccountAuthentication accountAuthentication() { return (tenant,login,password)->{throw new IllegalStateException("Account storage unavailable");}; }
    @Bean AccountSessionState accountSessionState() { return (tenant,subject)->{throw new IllegalStateException("Account storage unavailable");}; }
}
