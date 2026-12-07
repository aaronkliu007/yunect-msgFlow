package com.yunect.msgflow.workflow;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import javax.sql.DataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="msgflow.mysql-module-isolation-test",matches="true")
class MySqlModuleIsolationTest {
    @Test void independentlyConfiguredAccountsCannotReadTheOtherModulesTables() {
        String coreUrl=System.getenv("MSGFLOW_TEST_MYSQL_URL"),workflowUrl=System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_URL");
        if(coreUrl==null||!coreUrl.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/msgflow_test(?:\\?.*)?")
                ||workflowUrl==null||!workflowUrl.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/msgflow_workflow_test(?:\\?.*)?"))
            throw new IllegalArgumentException("Expected isolated local test databases");
        new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(WorkflowStorageAutoConfiguration.class,DataSourceAutoConfiguration.class))
            .withPropertyValues("msgflow.workflow.storage.enabled=true", "spring.datasource.url="+coreUrl,
                "spring.datasource.username="+System.getenv("MSGFLOW_TEST_MYSQL_USER"),"spring.datasource.password="+System.getenv("MSGFLOW_TEST_MYSQL_PASSWORD"),
                "msgflow.workflow.storage.url="+workflowUrl,"msgflow.workflow.storage.username="+System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_USER"),
                "msgflow.workflow.storage.password="+System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_PASSWORD"))
            .run(ctx->{
                assertThat(ctx).hasNotFailed();
                try(var core=ctx.getBean("dataSource",DataSource.class).getConnection();var workflow=ctx.getBean("workflowDataSource",DataSource.class).getConnection()) {
                    for(var entry:java.util.List.of(new Object[]{core,"/db/core/mysql/V1__message_read_model.sql"},new Object[]{workflow,"/db/workflow/mysql/V3__work_item_card.sql"})) {
                        try(var stream=getClass().getResourceAsStream((String)entry[1])) {assertNotNull(stream);RunScript.execute((java.sql.Connection)entry[0],new InputStreamReader(stream,StandardCharsets.UTF_8));}
                    }
                    try(var s=core.createStatement()){
                        try(var own=s.executeQuery("SELECT * FROM msgflow_core_message")){assertFalse(own.next());}
                        assertEquals(1142,assertThrows(java.sql.SQLException.class,()->s.executeQuery("SELECT * FROM msgflow_workflow_test.msgflow_workflow_card")).getErrorCode());
                    }
                    try(var s=workflow.createStatement()){
                        try(var own=s.executeQuery("SELECT * FROM msgflow_workflow_card")){assertFalse(own.next());}
                        assertEquals(1142,assertThrows(java.sql.SQLException.class,()->s.executeQuery("SELECT * FROM msgflow_test.msgflow_core_message")).getErrorCode());
                    }
                } catch(Exception failure){throw new AssertionError(failure);}
            });
    }
}
