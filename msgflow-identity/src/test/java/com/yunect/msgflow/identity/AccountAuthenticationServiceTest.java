package com.yunect.msgflow.identity;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.yunect.foundation.security.PasswordHasher;
import static org.junit.jupiter.api.Assertions.*;

class AccountAuthenticationServiceTest {
    private final TestHasher hasher = new TestHasher();
    private final char[] password = "correct-password-123".toCharArray();
    private AccountAuthenticationService service(CredentialRepository repository) {
        return new AccountAuthenticationService(repository, hasher, "dummy-hash");
    }
    @Test void authenticatesOnlyTheEnabledAccountInTheRequestedTenant() {
        var account = new CredentialRepository.Credential("tenant-a", "alice", "subject-a", "good-hash", true);
        var auth = service((tenant, login) -> "tenant-a".equals(tenant) && "alice".equals(login) ? Optional.of(account) : Optional.empty());
        assertEquals("subject-a", auth.authenticate("tenant-a", "alice", password).orElseThrow().subjectId());
        assertTrue(auth.authenticate("tenant-b", "alice", password).isEmpty());
        assertEquals("dummy-hash", hasher.lastHash);
    }
    @Test void wrongPasswordAndDisabledAccountAreRejected() {
        var disabled = service((tenant, login) -> Optional.of(new CredentialRepository.Credential(tenant, login, "subject", "good-hash", false)));
        assertTrue(disabled.authenticate("tenant", "alice", password).isEmpty());
        assertEquals("good-hash", hasher.lastHash);
        var enabled = service((tenant, login) -> Optional.of(new CredentialRepository.Credential(tenant, login, "subject", "good-hash", true)));
        assertTrue(enabled.authenticate("tenant", "alice", "wrong-password".toCharArray()).isEmpty());
    }
    @Test void refusesRepositoryResultsFromAnotherTenantOrLogin() {
        var auth = service((tenant, login) -> Optional.of(new CredentialRepository.Credential("other", "alice", "subject", "good-hash", true)));
        assertThrows(IllegalStateException.class, () -> auth.authenticate("tenant", "alice", password));
    }
    @Test void repositoryFailureIsNotPresentedAsAnIncorrectPassword() {
        var auth = service((tenant, login) -> { throw new IllegalStateException("unavailable"); });
        assertThrows(IllegalStateException.class, () -> auth.authenticate("tenant", "alice", password));
    }
    @Test void refusesLoginIfAccountChangesDuringPasswordVerification() {
        var initial = new CredentialRepository.Credential("tenant", "alice", "subject", "good-hash", true, 0);
        for (var changed : new CredentialRepository.Credential[]{
                new CredentialRepository.Credential("tenant", "alice", "subject", "good-hash", false, 1),
                new CredentialRepository.Credential("tenant", "alice", "subject", "new-hash", true, 1)}) {
            var reads = new java.util.concurrent.atomic.AtomicInteger();
            var auth = service((tenant, login) -> Optional.of(reads.getAndIncrement() == 0 ? initial : changed));
            assertTrue(auth.authenticate("tenant", "alice", password).isEmpty());
            assertEquals(2, reads.get());
        }
    }
    @Test void realFoundationPasswordHasherVerifiesStoredCredentials() {
        var realHasher = new org.yunect.foundation.security.Pbkdf2PasswordHasher();
        String stored = realHasher.hash(password);
        String dummy = realHasher.hash("different-password-456".toCharArray());
        var auth = new AccountAuthenticationService((tenant, login) -> "alice".equals(login)
                ? Optional.of(new CredentialRepository.Credential(tenant, login, "subject", stored, true)) : Optional.empty(), realHasher, dummy);
        assertEquals("subject", auth.authenticate("tenant", "alice", password).orElseThrow().subjectId());
        assertTrue(auth.authenticate("tenant", "alice", "wrong-password".toCharArray()).isEmpty());
        assertTrue(auth.authenticate("tenant", "missing", password).isEmpty());
        assertFalse(new CredentialRepository.Credential("tenant", "alice", "subject", stored, true).toString().contains(stored));
    }
    static final class TestHasher implements PasswordHasher {
        String lastHash;
        @Override public String hash(char[] input) { throw new UnsupportedOperationException(); }
        @Override public boolean verify(char[] input, String encoded) {
            lastHash = encoded;
            return "good-hash".equals(encoded) && java.util.Arrays.equals(input, "correct-password-123".toCharArray());
        }
    }
}
