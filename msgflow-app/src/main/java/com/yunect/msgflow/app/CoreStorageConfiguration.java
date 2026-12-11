package com.yunect.msgflow.app;

import com.yunect.msgflow.core.JdbcMessageAccess;
import com.yunect.msgflow.core.JdbcMessageWriter;
import com.yunect.msgflow.core.JdbcDirectConversations;
import com.yunect.msgflow.core.JdbcMessageRefreshQueue;
import com.yunect.msgflow.core.api.ContactEligibility;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/** Requires an explicitly provided core-only DataSource; does not create schemas or accounts. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "msgflow.core.storage", name = "enabled", havingValue = "true")
class CoreStorageConfiguration {
    @Bean JdbcMessageAccess coreMessageAccess(@Qualifier("dataSource") DataSource dataSource,Environment env) { return new JdbcMessageAccess(dataSource,env.getProperty("msgflow.core.directory.enabled",Boolean.class,false)); }
    @Bean @ConditionalOnProperty(prefix="msgflow.core.read-state",name="enabled",havingValue="true")
    com.yunect.msgflow.core.JdbcMessageReadState messageReadState(@Qualifier("dataSource") DataSource dataSource,Environment env) {return new com.yunect.msgflow.core.JdbcMessageReadState(dataSource,env.getProperty("msgflow.core.directory.enabled",Boolean.class,false));}
    @Bean JdbcMessageWriter coreMessageWriter(@Qualifier("dataSource") DataSource dataSource,Environment env) { return new JdbcMessageWriter(dataSource,Clock.systemUTC(),env.getProperty("msgflow.core.directory.enabled",Boolean.class,false),env.getProperty("msgflow.core.refresh-events.enabled",Boolean.class,false),env.getProperty("msgflow.core.read-state.enabled",Boolean.class,false),env.getProperty("msgflow.core.replies.enabled",Boolean.class,false),env.getProperty("msgflow.core.mentions.enabled",Boolean.class,false)); }
    @Bean @ConditionalOnProperty(prefix="msgflow.core.mentions",name="enabled",havingValue="true")
    com.yunect.msgflow.core.JdbcMessageMentions messageMentions(@Qualifier("dataSource") DataSource dataSource,Environment env) {
        if(!env.getProperty("msgflow.core.group.enabled",Boolean.class,false)||!env.getProperty("msgflow.core.read-state.enabled",Boolean.class,false))throw new IllegalStateException("Mentions require group conversations and read state");
        return new com.yunect.msgflow.core.JdbcMessageMentions(dataSource,env.getProperty("msgflow.core.directory.enabled",Boolean.class,false));
    }
    @Bean @ConditionalOnProperty(prefix="msgflow.core.refresh-events",name="enabled",havingValue="true")
    JdbcMessageRefreshQueue messageRefreshQueue(@Qualifier("dataSource") DataSource dataSource,Environment env) {return new JdbcMessageRefreshQueue(dataSource,Clock.systemUTC(),env.getProperty("msgflow.core.directory.enabled",Boolean.class,false),env.getProperty("msgflow.core.group.enabled",Boolean.class,false));}
    @Bean @ConditionalOnProperty(prefix="msgflow.core.group",name="enabled",havingValue="true")
    com.yunect.msgflow.core.JdbcGroupConversations groupConversations(@Qualifier("dataSource") DataSource dataSource,ContactEligibility directory,Environment env) {
        return new com.yunect.msgflow.core.JdbcGroupConversations(dataSource,directory,Clock.systemUTC(),env.getProperty("msgflow.core.directory.enabled",Boolean.class,false));
    }
    @Bean @ConditionalOnProperty(prefix="msgflow.core.direct",name="enabled",havingValue="true")
    JdbcDirectConversations directConversations(@Qualifier("dataSource") DataSource dataSource,ContactEligibility directory,Environment env) {
        return new JdbcDirectConversations(dataSource,directory,Clock.systemUTC(),env.getProperty("msgflow.core.directory.enabled",Boolean.class,false));
    }
}
