package com.yunect.msgflow.app;

import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.assertj.core.api.Assertions.assertThat;

class InternalAccountConfigurationTest {
    private final ApplicationContextRunner runner=new ApplicationContextRunner()
            .withUserConfiguration(AccountManagementConfiguration.class,InternalAccountConfiguration.class,InternalAccountController.class);
    @Test void disabledByDefault() {
        runner.run(context -> assertThat(context).doesNotHaveBean(InternalAccountController.class));
    }
    @Test void enabledRequiresAccountsClientAndExplicitLimiter() {
        var enabled=runner.withBean("accountDataSource",DataSource.class,JdbcDataSource::new)
                .withPropertyValues("msgflow.accounts.enabled=true","msgflow.accounts.internal.enabled=true");
        enabled.withPropertyValues("msgflow.accounts.internal.client-id=identity-service").run(context -> assertThat(context).hasFailed());
        enabled.withPropertyValues("msgflow.accounts.internal.limit-mode=single-node").run(context -> assertThat(context).hasFailed());
        enabled.withPropertyValues("msgflow.accounts.internal.client-id=identity-service","msgflow.accounts.internal.limit-mode=single-node")
                .run(context -> {assertThat(context).hasNotFailed();assertThat(context).hasSingleBean(InternalAccountController.class);});
    }
}
