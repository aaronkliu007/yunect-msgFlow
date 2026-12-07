package com.yunect.msgflow.app;

import com.yunect.msgflow.identity.AccountAuthenticationService;
import com.yunect.msgflow.identity.JdbcAccountSessionState;
import com.yunect.msgflow.identity.JdbcCredentialRepository;
import com.yunect.msgflow.identity.api.AccountAuthentication;
import com.yunect.msgflow.identity.api.AccountSessionState;
import java.util.Arrays;
import java.util.UUID;
import java.time.Clock;
import java.time.Duration;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.yunect.foundation.security.Pbkdf2PasswordHasher;
import org.yunect.foundation.security.InMemoryFixedWindowRateLimitPolicy;
import org.yunect.foundation.security.RateLimitPolicy;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(prefix="msgflow.accounts.internal",name="enabled",havingValue="true")
class InternalAccountConfiguration {
    @Bean AccountAuthentication accountAuthentication(JdbcCredentialRepository repository) {
        var hasher=new Pbkdf2PasswordHasher(); var dummy=UUID.randomUUID().toString().toCharArray();
        try {return new AccountAuthenticationService(repository,hasher,hasher.hash(dummy));}
        finally {Arrays.fill(dummy,'\0');}
    }
    @Bean AccountSessionState accountSessionState(@Qualifier("accountDataSource") DataSource source,JdbcCredentialRepository repository) {
        return new JdbcAccountSessionState(source);
    }
    /** 仅供显式选择的单实例试用；集群须提供共享限流策略。 */
    @Bean(name="identityLoginRateLimit")
    @ConditionalOnProperty(prefix="msgflow.accounts.internal",name="limit-mode",havingValue="single-node")
    @ConditionalOnMissingBean(name="identityLoginRateLimit")
    RateLimitPolicy singleNodeLimit() {return new InMemoryFixedWindowRateLimitPolicy(30,Duration.ofMinutes(1),Clock.systemUTC());}
}
