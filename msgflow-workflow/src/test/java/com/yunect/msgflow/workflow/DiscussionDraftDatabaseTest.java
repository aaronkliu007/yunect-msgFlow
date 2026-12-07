package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.JdbcMessageAccess;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DiscussionDraftDatabaseTest {
    @Test void selectedSourcesAreReadThroughCoreAndDisappearAfterRevocation() throws Exception {
        var source = new JdbcDataSource();
        source.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        try (Connection c = source.getConnection(); Statement s = c.createStatement();
             var reader = new InputStreamReader(getClass().getResourceAsStream("/db/core/V1__message_read_model.sql"), StandardCharsets.UTF_8)) {
            RunScript.execute(c, reader);
            s.execute("INSERT INTO msgflow_core_membership VALUES ('https://identity.example.test','tenant-a','room','employee', TIMESTAMP '2026-11-20 10:00:00', FALSE, TRUE)");
            s.execute("INSERT INTO msgflow_core_message VALUES ('https://identity.example.test','tenant-a','room','before', TIMESTAMP '2026-11-20 09:00:00', 'old','employee'), ('https://identity.example.test','tenant-a','room','after', TIMESTAMP '2026-11-20 10:00:00', 'new','employee')");
        }
        var service = new DiscussionDraftService(new JdbcMessageAccess(source));
        assertEquals("new", service.prepare(identity("employee"), "room", List.of("after")).editableText());
        assertThrows(IllegalStateException.class, () -> service.prepare(identity("employee"), "room", List.of("after", "before")));
        try (Connection c = source.getConnection(); Statement s = c.createStatement()) {
            s.executeUpdate("UPDATE msgflow_core_membership SET active = FALSE WHERE subject_id = 'employee'");
        }
        assertThrows(IllegalStateException.class, () -> service.prepare(identity("employee"), "room", List.of("after")));
    }
    private static ChatIdentity identity(String subject) { return new ChatIdentity("https://identity.example.test", "tenant-a", subject); }
}
