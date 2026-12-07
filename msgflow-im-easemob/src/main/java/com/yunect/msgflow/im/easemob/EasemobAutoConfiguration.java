package com.yunect.msgflow.im.easemob;

import com.yunect.msgflow.im.RefreshDeliveryAutoConfiguration;
import com.yunect.msgflow.core.api.EmployeeDirectory;
import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.env.Environment;
import org.yunect.foundation.oidc.TrustedOidcTransport;
import javax.sql.DataSource;

/** 仅在明确启用时装配；账号映射必须由产品提供。 */
@AutoConfiguration(before = RefreshDeliveryAutoConfiguration.class)
@ConditionalOnProperty(prefix = "msgflow.im.easemob", name = "enabled", havingValue = "true")
public class EasemobAutoConfiguration {
    @Bean(destroyMethod = "close") Network easemobNetwork(Environment env) {
        if (!env.getProperty("msgflow.modules.im-delivery.enabled", Boolean.class, false))
            throw new IllegalStateException("IM delivery module must be enabled");
        var origin = URI.create(env.getRequiredProperty("msgflow.im.easemob.origin"));
        new EasemobEndpoint(origin, env.getRequiredProperty("msgflow.im.easemob.org"), env.getRequiredProperty("msgflow.im.easemob.app"));
        return new Network(new TrustedOidcTransport(Map.of(origin, List.of()), Map.of()));
    }
    @Bean EasemobAppToken easemobAppToken(Environment env, Network network) {
        return new EasemobAppToken(URI.create(env.getRequiredProperty("msgflow.im.easemob.origin")),
            env.getRequiredProperty("msgflow.im.easemob.org"), env.getRequiredProperty("msgflow.im.easemob.app"),
            env.getRequiredProperty("msgflow.im.easemob.client-id"), env.getRequiredProperty("msgflow.im.easemob.client-secret"), network.transport, Clock.systemUTC());
    }
    @Bean EasemobSignalTransport easemobSignalTransport(Environment env, Network network, EasemobAppToken token, EasemobAccountMapping mapping) {
        return new EasemobSignalTransport(URI.create(env.getRequiredProperty("msgflow.im.easemob.origin")),
            env.getRequiredProperty("msgflow.im.easemob.org"), env.getRequiredProperty("msgflow.im.easemob.app"),
            env.getRequiredProperty("msgflow.im.easemob.system-user"), network.transport, token, mapping::find);
    }
    @Configuration(proxyBeanMethods=false)
    @ConditionalOnProperty(prefix="msgflow.im.easemob.mapping",name="enabled",havingValue="true")
    static class MappingConfiguration {
        @Bean JdbcEasemobAccountMapping easemobAccountMapping(@Qualifier("easemobDataSource") DataSource source,
                @Qualifier("dataSource") ObjectProvider<DataSource> core, @Qualifier("workflowDataSource") ObjectProvider<DataSource> workflow,
                @Qualifier("accountDataSource") ObjectProvider<DataSource> accounts,
                EmployeeDirectory directory, Environment env) {
            if(source==core.getIfAvailable()||source==workflow.getIfAvailable()||source==accounts.getIfAvailable())throw new IllegalStateException("IM mapping data source must be distinct");
            return new JdbcEasemobAccountMapping(source,directory,URI.create(env.getRequiredProperty("msgflow.im.easemob.origin")),
                env.getRequiredProperty("msgflow.im.easemob.org"),env.getRequiredProperty("msgflow.im.easemob.app"));
        }
        @Bean
        @ConditionalOnProperty(prefix="msgflow.im.credentials",name="enabled",havingValue="true")
        EasemobUserCredentials easemobUserCredentials(Environment env,Network network,EasemobAppToken token,JdbcEasemobAccountMapping mapping) {
            return new EasemobUserCredentials(URI.create(env.getRequiredProperty("msgflow.im.easemob.origin")),
                env.getRequiredProperty("msgflow.im.easemob.org"),env.getRequiredProperty("msgflow.im.easemob.app"),
                network.transport,token,mapping,Clock.systemUTC());
        }
    }
    static final class Network implements AutoCloseable {
        final TrustedOidcTransport transport;
        Network(TrustedOidcTransport transport) { this.transport = transport; }
        @Override public void close() throws IOException { transport.close(); }
    }
}
