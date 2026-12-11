package com.yunect.msgflow.app;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Statement;
import java.util.Optional;
import java.util.UUID;
import com.yunect.msgflow.core.api.ChatIdentity;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfSystemProperty(named="msgflow.notification-assembly-test", matches="true")
class NotificationCoreAssemblyTest {
    @Test void installedNotificationUsesCoreAuthorizationAndRechecksRevocation() throws Exception {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        try (var connection=source.getConnection(); Statement statement=connection.createStatement();
             var reader=new InputStreamReader(getClass().getResourceAsStream("/db/core/V1__message_read_model.sql"), StandardCharsets.UTF_8)) {
            RunScript.execute(connection,reader);
            statement.execute("INSERT INTO msgflow_core_membership VALUES ('https://msgflow.local','tenant','room','alice',TIMESTAMP '2026-01-01 00:00:00',TRUE,TRUE)");
            statement.execute("INSERT INTO msgflow_core_message VALUES ('https://msgflow.local','tenant','room','message',TIMESTAMP '2026-01-01 00:00:00','private','alice')");
        }
        var autoConfig=Class.forName("com.yunect.msgflow.notification.NotificationAutoConfiguration");
        var api=Class.forName("com.yunect.msgflow.notification.api.MessageNoticePreview");
        var preview=api.getMethod("preview",ChatIdentity.class,String.class,String.class);
        new ApplicationContextRunner().withUserConfiguration(CoreStorageConfiguration.class)
            .withConfiguration(AutoConfigurations.of(autoConfig))
            .withPropertyValues("msgflow.core.storage.enabled=true","msgflow.modules.notification.enabled=true")
            .withBean("dataSource",javax.sql.DataSource.class,()->source)
            .run(context->{
                assertThat(context).hasNotFailed();
                var service=context.getBean(api);
                var alice=new ChatIdentity("https://msgflow.local","tenant","alice");
                try {
                    assertThat((Optional<?>)preview.invoke(service,alice,"room","message")).isEqualTo(Optional.of("private"));
                    try(var connection=source.getConnection();var statement=connection.createStatement()) {
                        statement.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE WHERE subject_id='alice'");
                    }
                    assertThat((Optional<?>)preview.invoke(service,alice,"room","message")).isEmpty();
                } catch (Exception failure) { throw new AssertionError(failure); }
            });
    }
}
