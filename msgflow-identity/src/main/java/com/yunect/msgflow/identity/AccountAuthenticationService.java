package com.yunect.msgflow.identity;

import com.yunect.msgflow.identity.api.AccountAuthentication;
import java.util.Objects;
import java.util.Optional;
import org.yunect.foundation.security.PasswordHasher;

/** 仅提供领域验证；传输认证、限流和持久化由后续装配。 */
public final class AccountAuthenticationService implements AccountAuthentication {
    private final CredentialRepository credentials;
    private final PasswordHasher passwords;
    private final String dummyHash;

    public AccountAuthenticationService(CredentialRepository credentials, PasswordHasher passwords, String dummyHash) {
        this.credentials = Objects.requireNonNull(credentials);
        this.passwords = Objects.requireNonNull(passwords);
        if (dummyHash == null || dummyHash.isBlank()) throw new IllegalArgumentException("Missing dummy password hash");
        this.dummyHash = dummyHash;
    }

    @Override public Optional<AuthenticatedAccount> authenticate(String tenantId, String loginName, char[] password) {
        if (tenantId == null || tenantId.isBlank() || tenantId.length() > 128 || loginName == null || loginName.isBlank()
                || loginName.length() > 255 || password == null || password.length == 0 || password.length > 512) {
            return Optional.empty();
        }
        var found = Objects.requireNonNull(credentials.find(tenantId, loginName));
        if (found.isPresent()) {
            var account = found.get();
            if (!tenantId.equals(account.tenantId()) || !loginName.equals(account.loginName())
                    || account.subjectId() == null || account.subjectId().isBlank() || account.passwordHash() == null || account.passwordHash().isBlank() || account.version() < 0) {
                throw new IllegalStateException("Invalid account record");
            }
            boolean valid = passwords.verify(password, account.passwordHash());
            if (!valid || !account.enabled()) return Optional.empty();
            var current = Objects.requireNonNull(credentials.find(tenantId, loginName));
            return current.filter(account::equals).map(ignored -> new AuthenticatedAccount(tenantId, account.subjectId(), account.version()));
        }
        passwords.verify(password, dummyHash);
        return Optional.empty();
    }
}
