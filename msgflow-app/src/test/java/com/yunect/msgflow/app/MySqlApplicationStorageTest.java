package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.MessageAccess;
import com.yunect.msgflow.core.api.MessageWriter;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import javax.sql.DataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named = "msgflow.mysql-boot-test", matches = "true")
@SpringBootTest(properties = {"spring.main.web-application-type=none", "msgflow.core.storage.enabled=true"})
class MySqlApplicationStorageTest {
    @Autowired DataSource dataSource;
    @Autowired MessageWriter writer;
    @Autowired MessageAccess reader;

    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) {
        String url = System.getenv("MSGFLOW_TEST_MYSQL_URL");
        if (url == null || !url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/msgflow_test(?:\\?.*)?"))
            throw new IllegalArgumentException("Expected isolated local test database");
        properties.add("spring.datasource.url", () -> url);
        properties.add("spring.datasource.username", () -> System.getenv("MSGFLOW_TEST_MYSQL_USER"));
        properties.add("spring.datasource.password", () -> System.getenv("MSGFLOW_TEST_MYSQL_PASSWORD"));
    }

    @Test void applicationCreatesPooledDataSourceAndUsesCoreStorage() throws Exception {
        assertEquals("com.zaxxer.hikari.HikariDataSource", dataSource.getClass().getName());
        try (var connection = dataSource.getConnection(); var schema = getClass().getResourceAsStream("/db/core/mysql/V1__message_read_model.sql")) {
            assertNotNull(schema);
            RunScript.execute(connection, new InputStreamReader(schema, StandardCharsets.UTF_8));
            try (var s = connection.createStatement()) {
                s.execute("INSERT INTO msgflow_core_membership VALUES ('https://identity.example.test','tenant','room','employee', TIMESTAMP '2020-01-01 00:00:00', FALSE, TRUE)");
            }
        }
        var actor = new ChatIdentity("https://identity.example.test", "tenant", "employee");
        assertTrue(writer.send(actor, "room", "msg", "hello").isPresent());
        assertEquals("hello", reader.readVisiblePreview(actor, "room", "msg").orElseThrow());
        assertTrue(reader.readVisiblePreview(new ChatIdentity(actor.issuer(), "other", actor.subjectId()), "room", "msg").isEmpty());
    }
}
