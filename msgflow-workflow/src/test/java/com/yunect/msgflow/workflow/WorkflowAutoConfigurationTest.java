package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.MessageSelectionAccess;
import com.yunect.msgflow.workflow.api.DiscussionDrafts;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.assertj.core.api.Assertions.assertThat;

class WorkflowAutoConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(WorkflowAutoConfiguration.class));
    @Test void disabledByDefault() { runner.run(ctx -> assertThat(ctx).doesNotHaveBean(DiscussionDrafts.class)); }
    @Test void enabledRequiresCoreSelectionContract() {
        runner.withPropertyValues("msgflow.modules.workflow.enabled=true").run(ctx -> assertThat(ctx).hasFailed());
    }
    @Test void enabledUsesCoreSelectionContract() {
        runner.withPropertyValues("msgflow.modules.workflow.enabled=true")
                .withBean(MessageSelectionAccess.class, () -> (subject, conversation, messages) -> Optional.empty())
                .run(ctx -> assertThat(ctx).hasSingleBean(DiscussionDrafts.class));
    }
    @Test void creationRequiresSeparateStoreCreatorAndLinkContract(){
        var base=runner.withPropertyValues("msgflow.modules.workflow.enabled=true","msgflow.modules.workflow.creation.enabled=true")
            .withBean(MessageSelectionAccess.class,()->(actor,conversation,ids)->Optional.empty())
            .withBean("workflowDataSource",javax.sql.DataSource.class,org.h2.jdbcx.JdbcDataSource::new);
        base.run(ctx->assertThat(ctx).hasFailed());
        var creator=(com.yunect.msgflow.workflow.api.WorkItemCreator)(actor,item,title,type)->{};
        var links=new com.yunect.msgflow.workflow.api.DiscussionLinks(){
            public boolean link(com.yunect.msgflow.core.api.ChatIdentity actor,WorkItem item,Source source){return false;}
            public Optional<Source> source(com.yunect.msgflow.core.api.ChatIdentity actor,WorkItem item){return Optional.empty();}
        };
        base.withBean(com.yunect.msgflow.workflow.api.WorkItemCreator.class,()->creator)
            .withBean(com.yunect.msgflow.workflow.api.DiscussionLinks.class,()->links)
            .run(ctx->assertThat(ctx).hasSingleBean(com.yunect.msgflow.workflow.api.DiscussionWorkItems.class));
        var shared=new org.h2.jdbcx.JdbcDataSource();
        runner.withPropertyValues("msgflow.modules.workflow.enabled=true","msgflow.modules.workflow.creation.enabled=true")
            .withBean(MessageSelectionAccess.class,()->(actor,conversation,ids)->Optional.empty())
            .withBean("dataSource",javax.sql.DataSource.class,()->shared).withBean("workflowDataSource",javax.sql.DataSource.class,()->shared)
            .withBean(com.yunect.msgflow.workflow.api.WorkItemCreator.class,()->creator).withBean(com.yunect.msgflow.workflow.api.DiscussionLinks.class,()->links)
            .run(ctx->assertThat(ctx).hasFailed());
    }
    @Test void linksRequireExplicitWorkflowDataSourceAndWorkItemAuthorization() {
        var selection=(MessageSelectionAccess)(actor, conversation, ids)->Optional.empty();
        var authorization=new com.yunect.msgflow.workflow.api.WorkItemAuthorization() {
            public boolean canRead(com.yunect.msgflow.core.api.ChatIdentity actor,com.yunect.msgflow.workflow.api.DiscussionLinks.WorkItem item){return false;}
            public boolean canLink(com.yunect.msgflow.core.api.ChatIdentity actor,com.yunect.msgflow.workflow.api.DiscussionLinks.WorkItem item){return false;}
        };
        var enabled=runner.withPropertyValues("msgflow.modules.workflow.enabled=true","msgflow.modules.workflow.links.enabled=true").withBean(MessageSelectionAccess.class,()->selection);
        enabled.run(ctx->assertThat(ctx).hasFailed());
        enabled.withBean(com.yunect.msgflow.workflow.api.WorkItemAuthorization.class,()->authorization).run(ctx->assertThat(ctx).hasFailed());
        enabled.withBean("dataSource",javax.sql.DataSource.class,org.h2.jdbcx.JdbcDataSource::new)
            .withBean(com.yunect.msgflow.workflow.api.WorkItemAuthorization.class,()->authorization)
            .run(ctx->assertThat(ctx).hasFailed());
        enabled.withBean("workflowDataSource",javax.sql.DataSource.class,org.h2.jdbcx.JdbcDataSource::new)
            .run(ctx->assertThat(ctx).hasFailed());
        enabled.withBean("workflowDataSource",javax.sql.DataSource.class,org.h2.jdbcx.JdbcDataSource::new)
            .withBean(com.yunect.msgflow.workflow.api.WorkItemAuthorization.class,()->authorization)
            .run(ctx->assertThat(ctx).hasSingleBean(com.yunect.msgflow.workflow.api.DiscussionLinks.class));
        var shared=new org.h2.jdbcx.JdbcDataSource();
        enabled.withBean("dataSource",javax.sql.DataSource.class,()->shared)
            .withBean("workflowDataSource",javax.sql.DataSource.class,()->shared)
            .withBean(com.yunect.msgflow.workflow.api.WorkItemAuthorization.class,()->authorization)
            .run(ctx->assertThat(ctx).hasFailed());
    }
    @Test void externalLinksRequireIndependentAuthorizationAndStorage() {
        var base=runner.withPropertyValues("msgflow.modules.workflow.enabled=true","msgflow.modules.workflow.external-links.enabled=true")
            .withBean(MessageSelectionAccess.class,()->(actor,conversation,ids)->Optional.empty())
            .withBean("workflowDataSource",javax.sql.DataSource.class,org.h2.jdbcx.JdbcDataSource::new);
        base.run(ctx->assertThat(ctx).hasFailed());
        var authorization=new com.yunect.msgflow.workflow.api.ExternalWorkItemAuthorization(){
            public boolean canRead(com.yunect.msgflow.core.api.ChatIdentity a,com.yunect.msgflow.workflow.api.ExternalDiscussionLinks.WorkItem w){return false;}
            public boolean canLink(com.yunect.msgflow.core.api.ChatIdentity a,com.yunect.msgflow.workflow.api.ExternalDiscussionLinks.WorkItem w){return false;}
        };
        base.withBean(com.yunect.msgflow.workflow.api.ExternalWorkItemAuthorization.class,()->authorization)
            .run(ctx->assertThat(ctx).hasSingleBean(com.yunect.msgflow.workflow.api.ExternalDiscussionLinks.class));
    }
    @Test void openDiscussionGrantsRequireCurrentOwnerStatusAndSeparateStorage() {
        var base=runner.withPropertyValues("msgflow.modules.workflow.enabled=true","msgflow.modules.workflow.open-grants.enabled=true")
            .withBean(MessageSelectionAccess.class,()->(actor,conversation,ids)->Optional.empty())
            .withBean("workflowDataSource",javax.sql.DataSource.class,org.h2.jdbcx.JdbcDataSource::new);
        base.run(ctx->assertThat(ctx).hasFailed());
        base.withBean(com.yunect.msgflow.workflow.api.DiscussionGrantOwnerStatus.class,()->actor->true)
            .run(ctx->assertThat(ctx).hasSingleBean(com.yunect.msgflow.workflow.api.OpenDiscussionGrants.class));
    }
}
