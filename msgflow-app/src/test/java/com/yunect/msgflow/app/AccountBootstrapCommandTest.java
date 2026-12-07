package com.yunect.msgflow.app;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Queue;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AccountBootstrapCommandTest {
    private static final class Input implements AccountBootstrapCommand.Input {
        final Queue<String> lines = new ArrayDeque<>();
        final char[] dbPassword = "database-secret".toCharArray();
        final char[] password = "initial-password-123".toCharArray();
        final char[] confirmation = "initial-password-123".toCharArray();
        final Queue<char[]> secrets = new ArrayDeque<>(java.util.List.of(dbPassword, password, confirmation));
        final StringBuilder output = new StringBuilder();
        Input(String answer) { lines.addAll(java.util.List.of("jdbc:mysql://localhost/msgflow_identity", "identity_user", "tenant", "subject", "admin", answer)); }
        public String readLine(String prompt) { return lines.remove(); }
        public char[] readPassword(String prompt) { return secrets.remove(); }
        public void print(String value) { output.append(value); }
        void assertCleared() { for (char[] value : new char[][]{dbPassword,password,confirmation}) for (char c : value) assertEquals('\0',c); }
    }

    @Test void confirmedExecutionClearsSecretsAndDoesNotPrintThem() {
        var input = new Input("CONFIRM"); var calls = new AtomicInteger();
        int result = AccountBootstrapCommand.run(input, (url, user, db, actor, login, password) -> {
            calls.incrementAndGet(); assertEquals("identity_user",user); assertEquals("tenant",actor.tenantId());
            assertEquals("admin",login); assertArrayEquals("initial-password-123".toCharArray(),password);
        });
        assertEquals(0,result); assertEquals(1,calls.get()); input.assertCleared();
        assertFalse(input.output.toString().contains("secret")); assertFalse(input.output.toString().contains("initial-password"));
    }
    @Test void refusalAndPasswordMismatchNeverConnect() {
        var refused = new Input("NO"); var calls = new AtomicInteger();
        assertNotEquals(0,AccountBootstrapCommand.run(refused,(u,n,d,a,l,p)->calls.incrementAndGet()));
        refused.assertCleared(); assertEquals(0,calls.get());
        var mismatch = new Input("CONFIRM"); Arrays.fill(mismatch.confirmation,'x');
        assertNotEquals(0,AccountBootstrapCommand.run(mismatch,(u,n,d,a,l,p)->calls.incrementAndGet()));
        mismatch.assertCleared(); assertEquals(0,calls.get());
    }
    @Test void connectionFailureDoesNotExposeExceptionOrSecrets() {
        var input = new Input("CONFIRM");
        assertNotEquals(0,AccountBootstrapCommand.run(input,(u,n,d,a,l,p)->{throw new IllegalStateException("database-secret");}));
        input.assertCleared(); assertFalse(input.output.toString().contains("database-secret"));
    }
    @Test void confirmedCommandCreatesAccountInIsolatedDatabaseOnlyOnce() throws Exception {
        var ds = new org.h2.jdbcx.JdbcDataSource();
        ds.setURL("jdbc:h2:mem:bootstrap_command;DB_CLOSE_DELAY=-1");
        for (String name : new String[]{"V1__account.sql", "V2__account_audit.sql", "V3__account_administrator.sql", "V4__bootstrap.sql"}) {
            try (var stream = getClass().getResourceAsStream("/db/identity/" + name); var c = ds.getConnection(); var s = c.createStatement()) {
                assertNotNull(stream);
                for (String sql : new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split(";")) if (!sql.isBlank()) s.execute(sql);
            }
        }
        var bootstrap = new com.yunect.msgflow.identity.JdbcIdentityBootstrap(ds, new org.yunect.foundation.security.Pbkdf2PasswordHasher());
        AccountBootstrapCommand.Bootstrap execute = (u,n,d,a,l,p) -> bootstrap.create(a,l,p);
        var first = new Input("CONFIRM"); assertEquals(0,AccountBootstrapCommand.run(first,execute)); first.assertCleared();
        var second = new Input("CONFIRM"); assertNotEquals(0,AccountBootstrapCommand.run(second,execute)); second.assertCleared();
        try (var c=ds.getConnection(); var s=c.createStatement(); var rows=s.executeQuery("SELECT COUNT(*) FROM msgflow_identity_account")) {
            assertTrue(rows.next()); assertEquals(1,rows.getInt(1));
        }
    }
    @Test void urlContainingCredentialsIsRejectedBeforeSecretsOrConnection() {
        var invalid = new Input("CONFIRM"); invalid.lines.clear(); invalid.lines.add("jdbc:mysql://user:secret@localhost/db");
        assertNotEquals(0,AccountBootstrapCommand.run(invalid,(u,n,d,a,l,p)->fail("must not connect")));
        assertFalse(invalid.output.toString().contains("secret"));
    }
}
