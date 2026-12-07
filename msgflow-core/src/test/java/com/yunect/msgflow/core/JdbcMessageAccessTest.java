package com.yunect.msgflow.core;

import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.util.UUID;
import java.util.List;
import com.yunect.msgflow.core.api.ChatIdentity;
import static org.junit.jupiter.api.Assertions.*;

class JdbcMessageAccessTest {
    private JdbcDataSource dataSource;
    private JdbcMessageAccess access;

    @BeforeEach void setup() throws Exception {
        dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            try (var reader = new InputStreamReader(getClass().getResourceAsStream("/db/core/V1__message_read_model.sql"), StandardCharsets.UTF_8)) {
                RunScript.execute(c, reader);
            }
            s.execute("INSERT INTO msgflow_core_membership VALUES ('https://identity.example.test','tenant-a','room','member', TIMESTAMP '2026-11-20 10:00:00', FALSE, TRUE)");
            s.execute("INSERT INTO msgflow_core_message VALUES ('https://identity.example.test','tenant-a','room','old', TIMESTAMP '2026-11-20 09:59:59', 'old text','member'), ('https://identity.example.test','tenant-a','room','new', TIMESTAMP '2026-11-20 10:00:00', 'new text','member'), ('https://identity.example.test','tenant-a','other','foreign', TIMESTAMP '2026-11-20 10:00:00', 'secret','member')");
        }
        access = new JdbcMessageAccess(dataSource);
    }

    @Test void onlyCurrentMemberCanReadAndHistoryRespectsJoinTime() throws Exception {
        assertTrue(access.readVisiblePreview(identity("member"), "room", "old").isEmpty());
        assertEquals("new text", access.readVisiblePreview(identity("member"), "room", "new").orElseThrow());
        assertTrue(access.readVisiblePreview(identity("stranger"), "room", "new").isEmpty());
        assertTrue(access.readVisiblePreview(identity("member"), "room", "foreign").isEmpty());
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.executeUpdate("UPDATE msgflow_core_membership SET history_visible = TRUE");
        }
        assertEquals("old text", access.readVisiblePreview(identity("member"), "room", "old").orElseThrow());
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.executeUpdate("UPDATE msgflow_core_membership SET active = FALSE");
        }
        assertTrue(access.readVisiblePreview(identity("member"), "room", "new").isEmpty());
        assertTrue(access.readVisiblePreview(identity("member"), "room", "old").isEmpty());
    }

    @Test void sqlFailuresAreNotDisguisedAsPermissionDenial() throws Exception {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) { s.execute("DROP TABLE msgflow_core_message"); }
        assertThrows(IllegalStateException.class, () -> access.readVisiblePreview(identity("member"), "room", "new"));
    }

    @Test void treatsIdentifiersAsData() {
        assertTrue(access.readVisiblePreview(identity("member' OR '1'='1"), "room", "new").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> access.readVisiblePreview(identity(" "), "room", "new"));
    }

    @Test void selectionReturnsAllAuthorizedItemsInRequestedOrderOrNothing() throws Exception {
        assertEquals(List.of("new text"), access.readVisiblePreviews(identity("member"), "room", List.of("new")).orElseThrow());
        assertTrue(access.readVisiblePreviews(identity("member"), "room", List.of("new", "old")).isEmpty());
        assertTrue(access.readVisiblePreviews(identity("member"), "room", List.of("new", "foreign")).isEmpty());
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.executeUpdate("UPDATE msgflow_core_membership SET history_visible = TRUE");
        }
        assertEquals(List.of("new text", "old text"), access.readVisiblePreviews(identity("member"), "room", List.of("new", "old")).orElseThrow());
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.executeUpdate("UPDATE msgflow_core_membership SET active = FALSE");
        }
        assertTrue(access.readVisiblePreviews(identity("member"), "room", List.of("new", "old")).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> access.readVisiblePreviews(identity("member"), "room", List.of("new", "new")));
    }

    @Test void sameSubjectAndConversationCannotCrossTenantOrIssuer() throws Exception {
        var employee = new ChatIdentity("https://identity.example.test", "tenant-a", "member");
        var differentTenant = new ChatIdentity("https://identity.example.test", "tenant-b", "member");
        var differentIssuer = new ChatIdentity("https://other.example.test", "tenant-a", "member");
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute("INSERT INTO msgflow_core_membership (issuer, tenant_id, conversation_id, subject_id, joined_at, history_visible, active) VALUES ('https://identity.example.test','tenant-a','same','member', TIMESTAMP '2026-11-20 10:00:00', TRUE, TRUE)");
            s.execute("INSERT INTO msgflow_core_message (issuer, tenant_id, conversation_id, message_id, created_at, content, sender_subject_id) VALUES ('https://identity.example.test','tenant-a','same','secret', TIMESTAMP '2026-11-20 10:00:00', 'tenant secret','member')");
        }
        assertEquals("tenant secret", access.readVisiblePreview(employee, "same", "secret").orElseThrow());
        assertTrue(access.readVisiblePreview(differentTenant, "same", "secret").isEmpty());
        assertTrue(access.readVisiblePreview(differentIssuer, "same", "secret").isEmpty());
        assertTrue(access.readVisiblePreviews(differentTenant, "same", List.of("secret")).isEmpty());
    }
    private static ChatIdentity identity(String subject) { return new ChatIdentity("https://identity.example.test", "tenant-a", subject); }
}
