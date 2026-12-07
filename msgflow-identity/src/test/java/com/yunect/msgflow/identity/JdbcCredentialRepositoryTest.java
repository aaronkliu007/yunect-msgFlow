package com.yunect.msgflow.identity;

import com.yunect.msgflow.identity.api.AccountConflictException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.yunect.foundation.security.Pbkdf2PasswordHasher;
import static org.junit.jupiter.api.Assertions.*;

class JdbcCredentialRepositoryTest {
    @Test void persistsCredentialsWithTenantAndCaseIsolation() throws Exception {
        var ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        initialize(ds, true);
        var repo = new JdbcCredentialRepository(ds);
        var hasher = new Pbkdf2PasswordHasher();
        var password = "sample-password-123".toCharArray();
        var record = new CredentialRepository.Credential("tenant-a", "Alice", "subject-a", hasher.hash(password), true);
        repo.create(record, "administrator");
        repo.create(new CredentialRepository.Credential("tenant-b", "Alice", "subject-b", hasher.hash("other-password-123".toCharArray()), false), "administrator");
        assertThrows(AccountConflictException.class, () -> repo.create(record, "administrator"));
        assertThrows(AccountConflictException.class, () -> repo.create(new CredentialRepository.Credential("tenant-a", "other", "subject-a", record.passwordHash(), true), "administrator"));
        var auth = new AccountAuthenticationService(repo, hasher, hasher.hash("dummy-password-123".toCharArray()));
        var authenticated = auth.authenticate("tenant-a", "Alice", password).orElseThrow();
        assertEquals("subject-a", authenticated.subjectId()); assertEquals(0, authenticated.credentialVersion());
        assertTrue(auth.authenticate("tenant-a", "alice", password).isEmpty());
        assertTrue(auth.authenticate("tenant-b", "Alice", password).isEmpty());
        assertTrue(auth.authenticate("tenant-a", "Alice", "wrong-password".toCharArray()).isEmpty());
        var newPassword = "replacement-password-123".toCharArray();
        repo.changePassword("tenant-a", "Alice", 0, hasher.hash(newPassword), "administrator");
        assertEquals(1, auth.authenticate("tenant-a", "Alice", newPassword).orElseThrow().credentialVersion());
        assertTrue(auth.authenticate("tenant-a", "Alice", password).isEmpty());
    }
    @Test void accountStateTracksVersionAndTenantWithoutExposingCredentials() throws Exception {
        var ds=database(); initialize(ds,true);
        var repo=new JdbcCredentialRepository(ds);
        repo.create(new CredentialRepository.Credential("tenant-a","alice","same-subject","old-hash",true),"admin");
        repo.create(new CredentialRepository.Credential("tenant-b","bob","same-subject","other-hash",false),"admin");
        var states=new JdbcAccountSessionState(ds);
        var initial=states.find("tenant-a","same-subject").orElseThrow();
        assertTrue(initial.enabled()); assertEquals(0,initial.credentialVersion());
        assertFalse(states.find("tenant-b","same-subject").orElseThrow().enabled());
        assertTrue(states.find("tenant-c","same-subject").isEmpty());
        assertTrue(states.find("tenant-a","SAME-SUBJECT").isEmpty());
        repo.changePassword("tenant-a","alice",0,"new-hash","admin");
        assertEquals(1,states.find("tenant-a","same-subject").orElseThrow().credentialVersion());
        repo.setEnabled("tenant-a","alice",1,false,"admin");
        var disabled=states.find("tenant-a","same-subject").orElseThrow();
        assertFalse(disabled.enabled()); assertEquals(2,disabled.credentialVersion());
        assertFalse(disabled.toString().contains("hash"));
        assertThrows(IllegalArgumentException.class,()->states.find("tenant-a","\n"));
        var missing=database(); assertThrows(IllegalStateException.class,()->new JdbcAccountSessionState(missing).find("tenant-a","same-subject"));
    }
    @Test void unavailableStorageFailsClosed() {
        var ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:missing-schema-" + UUID.randomUUID());
        assertThrows(IllegalStateException.class, () -> new JdbcCredentialRepository(ds).find("tenant", "alice"));
    }
    @Test void changesAreVersionedAndAuditContainsNoPasswordHash() throws Exception {
        var ds = database(); initialize(ds, true);
        var repo = new JdbcCredentialRepository(ds);
        repo.create(new CredentialRepository.Credential("tenant", "alice", "subject", "old-hash", true), "administrator");
        repo.changePassword("tenant", "alice", 0, "new-hash", "administrator");
        assertThrows(AccountConflictException.class, () -> repo.setEnabled("tenant", "alice", 0, false, "administrator"));
        repo.setEnabled("tenant", "alice", 1, false, "administrator");
        var current = repo.find("tenant", "alice").orElseThrow();
        assertEquals(2, current.version()); assertFalse(current.enabled()); assertEquals("new-hash", current.passwordHash());
        try (var c=ds.getConnection(); var s=c.createStatement(); var rows=s.executeQuery("SELECT action,actor_subject FROM msgflow_identity_account_audit ORDER BY event_id")) {
            for (String action : new String[]{"CREATED", "PASSWORD_CHANGED", "DISABLED"}) { assertTrue(rows.next()); assertEquals(action, rows.getString(1)); assertEquals("administrator", rows.getString(2)); }
            assertFalse(rows.next());
        }
    }
    @Test void auditFailureRollsBackAccountChanges() throws Exception {
        var ds = database(); initialize(ds, false);
        var repo = new JdbcCredentialRepository(ds);
        assertThrows(IllegalStateException.class, () -> repo.create(new CredentialRepository.Credential("tenant", "alice", "subject", "hash", true), "administrator"));
        assertTrue(repo.find("tenant", "alice").isEmpty());
    }
    @Test void auditFailureRollsBackPasswordAndStatusUpdates() throws Exception {
        var ds = database(); initialize(ds, true);
        var repo = new JdbcCredentialRepository(ds);
        repo.create(new CredentialRepository.Credential("tenant", "alice", "subject", "old-hash", true), "administrator");
        try (var c=ds.getConnection(); var s=c.createStatement()) { s.execute("DROP TABLE msgflow_identity_account_audit"); }
        assertThrows(IllegalStateException.class, () -> repo.changePassword("tenant", "alice", 0, "new-hash", "administrator"));
        assertThrows(IllegalStateException.class, () -> repo.setEnabled("tenant", "alice", 0, false, "administrator"));
        var current=repo.find("tenant", "alice").orElseThrow();
        assertEquals("old-hash", current.passwordHash()); assertTrue(current.enabled()); assertEquals(0, current.version());
    }
    private static JdbcDataSource database() {
        var ds = new JdbcDataSource(); ds.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1"); return ds;
    }
    private void initialize(JdbcDataSource ds, boolean audit) throws Exception {
        for (String name : audit ? new String[]{"V1__account.sql", "V2__account_audit.sql"} : new String[]{"V1__account.sql"}) {
            try (var c=ds.getConnection(); var s=c.createStatement(); var in=getClass().getResourceAsStream("/db/identity/"+name)) {
                assertNotNull(in); s.execute(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }
}
