package com.yunect.msgflow.notification;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.JdbcMessageAccess;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NotificationAuthorizationIntegrationTest {
    @Test void previewRechecksMembershipAfterRevocation() throws Exception {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        try (Connection c = source.getConnection(); Statement s = c.createStatement();
             var reader = new InputStreamReader(getClass().getResourceAsStream("/db/core/V1__message_read_model.sql"), StandardCharsets.UTF_8)) {
            RunScript.execute(c, reader);
            s.execute("INSERT INTO msgflow_core_membership VALUES ('https://identity.example.test','tenant-a','room','user', TIMESTAMP '2026-11-20 10:00:00', TRUE, TRUE)");
            s.execute("INSERT INTO msgflow_core_message VALUES ('https://identity.example.test','tenant-a','room','msg', TIMESTAMP '2026-11-20 10:00:00', 'private','user')");
        }
        var notifications = new NotificationPreview(new JdbcMessageAccess(source));
        assertEquals("private", notifications.preview(identity("user"), "room", "msg").orElseThrow());
        try (Connection c = source.getConnection(); Statement s = c.createStatement()) {
            s.executeUpdate("UPDATE msgflow_core_membership SET active = FALSE WHERE subject_id = 'user'");
        }
        assertTrue(notifications.preview(identity("user"), "room", "msg").isEmpty());
    }
    private static ChatIdentity identity(String subject) { return new ChatIdentity("https://identity.example.test", "tenant-a", subject); }
}
