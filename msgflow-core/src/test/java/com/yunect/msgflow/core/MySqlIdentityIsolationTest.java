package com.yunect.msgflow.core;

import com.mysql.cj.jdbc.MysqlDataSource;
import com.yunect.msgflow.core.api.ChatIdentity;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.List;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.Executors;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

/** Only runs against the disposable msgFlow test database supplied by tools/test-core-mysql.ps1. */
@EnabledIfEnvironmentVariable(named = "MSGFLOW_TEST_MYSQL_URL", matches = ".+")
class MySqlIdentityIsolationTest {
    @Test void verifiesExactIdentityAndLeastPrivilegeOnRealMySql() throws Exception {
        String url = System.getenv("MSGFLOW_TEST_MYSQL_URL");
        assertTrue(url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/msgflow_test(?:\\?.*)?"));
        var source = new MysqlDataSource();
        source.setURL(url);
        source.setUser(System.getenv("MSGFLOW_TEST_MYSQL_USER"));
        source.setPassword(System.getenv("MSGFLOW_TEST_MYSQL_PASSWORD"));
        try (var connection = source.getConnection();
             var reader = new InputStreamReader(getClass().getResourceAsStream("/db/core/mysql/V1__message_read_model.sql"), StandardCharsets.UTF_8);
             var statement = connection.createStatement()) {
            RunScript.execute(connection, reader);
            statement.execute("INSERT INTO msgflow_core_membership VALUES ('https://id.test/realm','tenant-a','room','employee', TIMESTAMP '2026-11-20 10:00:00', TRUE, TRUE)");
            statement.execute("INSERT INTO msgflow_core_message VALUES ('https://id.test/realm','tenant-a','room','m1', TIMESTAMP '2026-11-20 10:00:00', 'secret','employee')");
            assertThrows(SQLException.class, () -> statement.executeQuery("SELECT user FROM mysql.user"));
        }
        var access = new JdbcMessageAccess(source);
        assertEquals("secret", access.readVisiblePreview(new ChatIdentity("https://id.test/realm", "tenant-a", "employee"), "room", "m1").orElseThrow());
        assertTrue(access.readVisiblePreview(new ChatIdentity("https://id.test/realm", "tenant-a", "Employee"), "room", "m1").isEmpty());
        assertTrue(access.readVisiblePreview(new ChatIdentity("https://id.test/realm", "tenant-a", "employee "), "room", "m1").isEmpty());
        assertTrue(access.readVisiblePreview(new ChatIdentity("https://id.test/realm", "TENANT-A", "employee"), "room", "m1").isEmpty());
        assertTrue(access.readVisiblePreviews(new ChatIdentity("https://id.test/REALM", "tenant-a", "employee"), "room", List.of("m1")).isEmpty());
        var actor = new ChatIdentity("https://id.test/realm", "tenant-a", "employee");
        var now = Instant.parse("2026-12-02T03:00:00Z");
        var writer = new JdbcMessageWriter(source, Clock.fixed(now, ZoneOffset.UTC));
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> writer.send(actor, "room", "message-2", "hello").orElseThrow());
            var second = pool.submit(() -> writer.send(actor, "room", "message-2", "hello").orElseThrow());
            assertEquals(first.get(), second.get());
            assertEquals(now, first.get().createdAt());
        }
        assertEquals("hello", access.readVisiblePreview(actor, "room", "message-2").orElseThrow());
        var page=access.listVisibleMessages(actor,"room",1,null).orElseThrow();
        assertEquals("message-2",page.getFirst().messageId()); assertEquals(now,page.getFirst().createdAt());
        var next=access.listVisibleMessages(actor,"room",1,new com.yunect.msgflow.core.api.MessageHistory.Cursor(page.getFirst().createdAt(),page.getFirst().messageId())).orElseThrow();
        assertEquals("m1",next.getFirst().messageId());
        assertTrue(access.listVisibleMessages(new ChatIdentity(actor.issuer(),"TENANT-A",actor.subjectId()),"room",10,null).isEmpty());
        assertThrows(IllegalStateException.class, () -> writer.send(actor, "room", "message-2", "different"));
        try (var connection = source.getConnection(); var statement = connection.createStatement()) {
            statement.execute("INSERT INTO msgflow_core_membership VALUES ('https://id.test/realm','tenant-a','room','peer', TIMESTAMP '2026-11-20 10:00:00', TRUE, TRUE)");
            assertThrows(IllegalStateException.class, () -> writer.send(new ChatIdentity("https://id.test/realm", "tenant-a", "peer"), "room", "message-2", "hello"));
            try (var result = statement.executeQuery("SELECT COUNT(*) FROM msgflow_core_message WHERE message_id='message-2'")) {
                assertTrue(result.next()); assertEquals(1, result.getInt(1));
            }
            statement.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE WHERE subject_id='employee'");
        }
        assertTrue(writer.send(actor, "room", "message-2", "hello").isEmpty());
        assertTrue(writer.send(actor, "room", "message-3", "hello").isEmpty());
        assertTrue(access.readVisiblePreview(actor, "room", "message-2").isEmpty());
        assertTrue(access.listVisibleMessages(actor,"room",10,null).isEmpty());
    }
}
