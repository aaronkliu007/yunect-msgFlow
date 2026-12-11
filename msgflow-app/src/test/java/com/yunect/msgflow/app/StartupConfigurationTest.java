package com.yunect.msgflow.app;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.assertj.core.api.Assertions.assertThat;

class StartupConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(MsgFlowApplication.class);

    @Test void directConversationRequiresTrustedContactEligibility() {
        var enabled=new ApplicationContextRunner().withUserConfiguration(CoreStorageConfiguration.class)
            .withPropertyValues("msgflow.core.storage.enabled=true","msgflow.core.direct.enabled=true")
            .withBean("dataSource",javax.sql.DataSource.class,org.h2.jdbcx.JdbcDataSource::new);
        enabled.run(context->assertThat(context).hasFailed());
        enabled.withBean(com.yunect.msgflow.core.api.ContactEligibility.class,()->(actor,target)->false)
            .run(context->assertThat(context).hasSingleBean(com.yunect.msgflow.core.api.DirectConversations.class));
    }

    @Test void applicationStartsWithRequiredCoreAndNoOptionalModule() {
        runner.run(context -> assertThat(context).hasSingleBean(MsgFlowApplication.AssemblyStatus.class));
    }

    @Test void applicationRejectsDisablingTheCore() {
        runner.withPropertyValues("msgflow.modules.core.enabled=false").run(context -> assertThat(context).hasFailed());
    }

    @Test void applicationCannotEnableNotificationWithoutItsImplementationOrAuthorization() {
        runner.withPropertyValues("msgflow.modules.notification.enabled=true").run(context -> assertThat(context).hasFailed());
    }

    @Test void applicationMustNotEnableExternalIdentity() {
        runner.withPropertyValues("yun.oidc.mode=resource-server").run(context -> assertThat(context).hasFailed());
    }

    @Test void applicationCannotEnableWorkflowWithoutImplementation() {
        runner.withPropertyValues("msgflow.modules.workflow.enabled=true").run(context -> assertThat(context).hasFailed());
    }
    @Test void applicationCannotEnableMissingImDeliveryModule() {
        runner.withPropertyValues("msgflow.modules.im-delivery.enabled=true").run(context->assertThat(context).hasFailed());
    }
    @Test void applicationRejectsPollingWithoutEnabledDelivery() {
        runner.withPropertyValues("msgflow.im.polling.enabled=true").run(context->assertThat(context).hasFailed());
    }
    @Test void handoffCannotStartWithoutWorkflowAndDevFlowAuthorization() {
        runner.withPropertyValues("msgflow.modules.workflow.handoff.enabled=true").run(context -> assertThat(context).hasFailed());
    }
    @Test void groupRefreshIsEnabledThroughApplicationConfiguration() throws Exception {
        var source=new org.h2.jdbcx.JdbcDataSource();source.setURL("jdbc:h2:mem:"+java.util.UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var connection=source.getConnection()) {
            for(var path:java.util.List.of("/db/core/V1__message_read_model.sql","/db/core/V2__direct_conversation.sql","/db/core/V6__message_refresh_outbox.sql","/db/core/V7__group_conversation.sql"))
                try(var input=getClass().getResourceAsStream(path)){org.h2.tools.RunScript.execute(connection,new java.io.InputStreamReader(input,java.nio.charset.StandardCharsets.UTF_8));}
            try(var statement=connection.createStatement()){
                statement.execute("INSERT INTO msgflow_core_group VALUES ('https://msgflow.local','tenant','room','Team','alice')");
                statement.execute("INSERT INTO msgflow_core_membership VALUES ('https://msgflow.local','tenant','room','alice',TIMESTAMP '2020-01-01 00:00:00',TRUE,TRUE),('https://msgflow.local','tenant','room','bob',TIMESTAMP '2020-01-01 00:00:00',TRUE,TRUE),('https://msgflow.local','tenant','room','charlie',TIMESTAMP '2020-01-01 00:00:00',TRUE,TRUE)");
            }
        }
        new ApplicationContextRunner().withUserConfiguration(CoreStorageConfiguration.class)
            .withPropertyValues("msgflow.core.storage.enabled=true","msgflow.core.group.enabled=true","msgflow.core.refresh-events.enabled=true")
            .withBean("dataSource",javax.sql.DataSource.class,()->source)
            .withBean(com.yunect.msgflow.core.api.ContactEligibility.class,()->(actor,target)->true)
            .run(context->{
                assertThat(context).hasNotFailed();
                var alice=new com.yunect.msgflow.core.api.ChatIdentity("https://msgflow.local","tenant","alice");
                assertThat(context.getBean(com.yunect.msgflow.core.JdbcMessageWriter.class).send(alice,"room","message","discussion")).isPresent();
                var queue=context.getBean(com.yunect.msgflow.core.api.MessageRefreshQueue.class);var claim=queue.claim().orElseThrow();
                assertThat(queue.recipients(claim).orElseThrow()).hasSize(3);assertThat(queue.complete(claim)).isTrue();
            });
    }
    @Test void coreStorageDoesNotFollowAnotherModulesPrimaryDataSource() {
        var core=new org.h2.jdbcx.JdbcDataSource();core.setURL("jdbc:h2:mem:"+java.util.UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var connection=core.getConnection();var input=getClass().getResourceAsStream("/db/core/V1__message_read_model.sql")) {
            org.h2.tools.RunScript.execute(connection,new java.io.InputStreamReader(input,java.nio.charset.StandardCharsets.UTF_8));
        } catch(Exception failure) { throw new IllegalStateException(failure); }
        var workflow=new org.h2.jdbcx.JdbcDataSource();workflow.setURL("jdbc:h2:mem:"+java.util.UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        new ApplicationContextRunner().withUserConfiguration(CoreStorageConfiguration.class)
            .withPropertyValues("msgflow.core.storage.enabled=true")
            .withBean("dataSource",javax.sql.DataSource.class,()->core)
            .withBean("workflowDataSource",javax.sql.DataSource.class,()->workflow,definition->definition.setPrimary(true))
            .run(context -> {
                assertThat(context).hasNotFailed();
                var actor=new com.yunect.msgflow.core.api.ChatIdentity("https://id.test","tenant","alice");
                assertThat(context.getBean(com.yunect.msgflow.core.api.JoinedConversations.class).listJoinedConversations(actor,10,null)).isEmpty();
            });
    }
    @Test void coreStorageSelectsItsOwnDataSourceWhenAnotherModuleIsInstalled() {
        new ApplicationContextRunner().withUserConfiguration(CoreStorageConfiguration.class)
            .withPropertyValues("msgflow.core.storage.enabled=true")
            .withBean("dataSource",javax.sql.DataSource.class,org.h2.jdbcx.JdbcDataSource::new)
            .withBean("workflowDataSource",javax.sql.DataSource.class,org.h2.jdbcx.JdbcDataSource::new)
            .run(context -> assertThat(context).hasSingleBean(com.yunect.msgflow.core.api.MessageHistory.class));
    }
}
