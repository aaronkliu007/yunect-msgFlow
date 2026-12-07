package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.MessageSelectionAccess;
import com.yunect.msgflow.workflow.api.DiscussionDrafts;
import com.yunect.msgflow.workflow.api.DiscussionLinks;
import com.yunect.msgflow.workflow.api.WorkItemAuthorization;
import com.yunect.msgflow.workflow.api.WorkItemCreator;
import com.yunect.msgflow.workflow.api.DiscussionWorkItems;
import com.yunect.msgflow.workflow.api.WorkItemCards;
import com.yunect.msgflow.core.api.MessageAccess;
import com.yunect.msgflow.core.api.MessageWriter;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

@AutoConfiguration
@ConditionalOnProperty(prefix = "msgflow.modules.workflow", name = "enabled", havingValue = "true")
public class WorkflowAutoConfiguration {
    @Bean DiscussionDrafts discussionDrafts(MessageSelectionAccess access) {
        return new DiscussionDraftService(access);
    }
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "msgflow.modules.workflow.open-grants", name = "enabled", havingValue = "true")
    static class OpenGrants {
        @Bean JdbcOpenDiscussionGrantStore openDiscussionGrantStore(@Qualifier("workflowDataSource") DataSource dataSource,
                @Qualifier("dataSource") ObjectProvider<DataSource> coreDataSource) {
            if(dataSource==coreDataSource.getIfAvailable())throw new IllegalStateException("Workflow and core data sources must be distinct");
            return new JdbcOpenDiscussionGrantStore(dataSource);
        }
        @Bean JdbcExternalDiscussionLinkStore grantLinkStore(@Qualifier("workflowDataSource") DataSource dataSource) { return new JdbcExternalDiscussionLinkStore(dataSource); }
        @Bean com.yunect.msgflow.workflow.api.OpenDiscussionGrants openDiscussionGrants(JdbcOpenDiscussionGrantStore store,@Qualifier("grantLinkStore") JdbcExternalDiscussionLinkStore links,MessageSelectionAccess messages,
                com.yunect.msgflow.workflow.api.DiscussionGrantOwnerStatus ownerStatus,ObjectProvider<MessageWriter> writer,ObjectProvider<MessageAccess> access) {
            return new OpenDiscussionGrantService(store,links,new org.yunect.foundation.security.Pbkdf2PasswordHasher(),messages,ownerStatus,java.time.Clock.systemUTC(),writer.getIfAvailable(),access.getIfAvailable());
        }
    }
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "msgflow.modules.workflow.external-links", name = "enabled", havingValue = "true")
    static class ExternalLinks {
        @Bean JdbcExternalDiscussionLinkStore externalLinkStore(@Qualifier("workflowDataSource") DataSource dataSource,
                @Qualifier("dataSource") ObjectProvider<DataSource> coreDataSource) {
            if(dataSource==coreDataSource.getIfAvailable())throw new IllegalStateException("Workflow and core data sources must be distinct");
            return new JdbcExternalDiscussionLinkStore(dataSource);
        }
        @Bean com.yunect.msgflow.workflow.api.ExternalDiscussionLinks externalDiscussionLinks(@Qualifier("externalLinkStore") JdbcExternalDiscussionLinkStore store,MessageSelectionAccess messages,
                com.yunect.msgflow.workflow.api.ExternalWorkItemAuthorization authorization) {
            return new ExternalDiscussionLinkService(store,messages,authorization);
        }
    }
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "msgflow.modules.workflow.object-links", name = "enabled", havingValue = "true")
    static class ObjectLinks {
        @Bean JdbcExternalObjectDiscussionStore externalObjectDiscussionStore(@Qualifier("workflowDataSource") DataSource dataSource,@Qualifier("dataSource") ObjectProvider<DataSource> coreDataSource) {
            if(dataSource==coreDataSource.getIfAvailable())throw new IllegalStateException("Workflow and core data sources must be distinct");
            return new JdbcExternalObjectDiscussionStore(dataSource);
        }
        @Bean com.yunect.msgflow.workflow.api.ExternalObjectDiscussionLinks externalObjectDiscussionLinks(JdbcExternalObjectDiscussionStore store,MessageSelectionAccess messages) {
            return new ExternalObjectDiscussionLinkService(store,messages);
        }
    }
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "msgflow.modules.workflow.cards", name = "enabled", havingValue = "true")
    static class Cards {
        @Bean JdbcWorkItemCardStore workflowCardStore(@Qualifier("workflowDataSource") DataSource dataSource,
                @Qualifier("dataSource") ObjectProvider<DataSource> coreDataSource) {
            if(dataSource==coreDataSource.getIfAvailable())throw new IllegalStateException("Workflow and core data sources must be distinct");
            return new JdbcWorkItemCardStore(dataSource);
        }
        @Bean WorkItemCards workItemCards(JdbcWorkItemCardStore store,DiscussionLinks links,WorkItemAuthorization authorization,
                MessageWriter writer,MessageAccess messages,WorkItemCards.DetailsReader details) {
            return new WorkItemCardService(store,links,authorization,writer,messages,details);
        }
    }
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "msgflow.modules.workflow.creation", name = "enabled", havingValue = "true")
    static class Creation {
        @Bean JdbcCreationStore workflowCreationStore(@Qualifier("workflowDataSource") DataSource dataSource,
                @Qualifier("dataSource") ObjectProvider<DataSource> coreDataSource) {
            if(dataSource==coreDataSource.getIfAvailable())throw new IllegalStateException("Workflow and core data sources must be distinct");
            return new JdbcCreationStore(dataSource);
        }
        @Bean DiscussionWorkItems discussionWorkItems(JdbcCreationStore store,DiscussionDrafts drafts,WorkItemCreator creator,DiscussionLinks links){
            return new DiscussionWorkItemService(store,drafts,creator,links);
        }
    }
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "msgflow.modules.workflow.links", name = "enabled", havingValue = "true")
    static class Links {
        @Bean JdbcDiscussionLinkStore workflowLinkStore(@Qualifier("workflowDataSource") DataSource dataSource,
                @Qualifier("dataSource") ObjectProvider<DataSource> coreDataSource) {
            if (dataSource == coreDataSource.getIfAvailable()) throw new IllegalStateException("Workflow and core data sources must be distinct");
            return new JdbcDiscussionLinkStore(dataSource);
        }
        @Bean DiscussionLinks discussionLinks(JdbcDiscussionLinkStore store, MessageSelectionAccess messages, WorkItemAuthorization authorization) {
            return new DiscussionLinkService(store, messages, authorization);
        }
    }
}
