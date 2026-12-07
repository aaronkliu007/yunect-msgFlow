package com.yunect.msgflow.identity;

import com.yunect.msgflow.identity.api.AccountManagement;
import com.yunect.msgflow.identity.api.AccountManagementAuthorization;
import java.util.Objects;
import org.yunect.foundation.security.PasswordHasher;

/** 仅提供领域管理能力；授权端口与可信操作者由应用组合根提供。 */
public final class AccountManagementService implements AccountManagement, com.yunect.msgflow.identity.api.AccountDirectory {
    private final JdbcCredentialRepository repository;
    private final PasswordHasher passwords;
    private final JdbcAccountAdministrators authorization;

    public AccountManagementService(JdbcCredentialRepository repository, PasswordHasher passwords, AccountManagementAuthorization authorization) {
        this.repository = Objects.requireNonNull(repository);
        this.passwords = Objects.requireNonNull(passwords);
        Objects.requireNonNull(authorization);
        if (!(authorization instanceof JdbcAccountAdministrators jdbc) || !repository.sharesDataSource(jdbc))
            throw new IllegalArgumentException("Account authorization requires the identity data source");
        this.authorization = jdbc;
    }

    @Override public void create(Actor actor, String loginName, String subjectId, char[] password) {
        requireAccess(actor); validate(loginName, 255); validate(subjectId, 255);
        String hash = passwords.hash(password);
        requireAccess(actor);
        repository.createAuthorized(new CredentialRepository.Credential(actor.tenantId(), loginName, subjectId, hash, true), actor, authorization);
    }

    @Override public void changePassword(Actor actor, String loginName, long expectedVersion, char[] password) {
        requireAccess(actor); validate(loginName, 255);
        String hash = passwords.hash(password);
        requireAccess(actor);
        repository.changePasswordAuthorized(actor, loginName, expectedVersion, hash, authorization);
    }

    @Override public void setEnabled(Actor actor, String loginName, long expectedVersion, boolean enabled) {
        requireAccess(actor); validate(loginName, 255);
        repository.setEnabledAuthorized(actor, loginName, expectedVersion, enabled, authorization);
    }

    @Override public boolean canManage(Actor actor) { return authorization.canManage(actor); }
    @Override public java.util.Optional<com.yunect.msgflow.identity.api.AccountDirectory.Account> findBySubject(Actor actor,String subjectId) {
        requireAccess(actor);validate(subjectId,255);
        return repository.findBySubjectAuthorized(actor,subjectId,authorization);
    }

    private void requireAccess(Actor actor) {
        if (actor == null || !authorization.canManage(actor)) throw new SecurityException("Account management denied");
    }
    private static void validate(String value, int max) {
        if (value == null || value.isBlank() || value.length() > max || value.chars().anyMatch(Character::isISOControl)) throw new IllegalArgumentException("Invalid account field");
    }
}
