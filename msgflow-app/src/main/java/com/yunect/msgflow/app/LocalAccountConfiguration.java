package com.yunect.msgflow.app;

import com.yunect.msgflow.identity.AccountAuthenticationService;
import com.yunect.msgflow.identity.JdbcAccountSessionState;
import com.yunect.msgflow.identity.JdbcCredentialRepository;
import com.yunect.msgflow.identity.api.AccountAuthentication;
import com.yunect.msgflow.identity.api.AccountSessionState;
import java.util.Arrays;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.yunect.foundation.security.Pbkdf2PasswordHasher;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(prefix="msgflow.accounts",name="enabled",havingValue="true")
class LocalAccountConfiguration {
    @Bean AccountAuthentication accountAuthentication(JdbcCredentialRepository repository) {
        var hasher=new Pbkdf2PasswordHasher(); var dummy=UUID.randomUUID().toString().toCharArray();
        try { return new AccountAuthenticationService(repository,hasher,hasher.hash(dummy)); }
        finally { Arrays.fill(dummy,'\0'); }
    }
    @Bean AccountSessionState accountSessionState(@Qualifier("accountDataSource") DataSource source) {
        return new JdbcAccountSessionState(source);
    }
}
