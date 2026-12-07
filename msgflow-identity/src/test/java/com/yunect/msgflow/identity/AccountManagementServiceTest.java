package com.yunect.msgflow.identity;

import com.yunect.msgflow.identity.api.AccountManagement;
import com.yunect.msgflow.identity.api.AccountConflictException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.yunect.foundation.security.Pbkdf2PasswordHasher;
import org.yunect.foundation.security.PasswordHasher;
import org.yunect.foundation.security.WeakCredentialException;
import static org.junit.jupiter.api.Assertions.*;

class AccountManagementServiceTest {
    private final AccountManagement.Actor alice = new AccountManagement.Actor("https://identity.example", "tenant-a", "admin");
    private JdbcDataSource database() throws Exception {
        var ds = new JdbcDataSource(); ds.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        for (String name : new String[]{"V1__account.sql", "V2__account_audit.sql", "V3__account_administrator.sql", "V4__bootstrap.sql"}) {
            try (var c=ds.getConnection(); var s=c.createStatement(); var in=getClass().getResourceAsStream("/db/identity/"+name)) {
                assertNotNull(in); for(String sql:new String(in.readAllBytes(), StandardCharsets.UTF_8).split(";"))if(!sql.isBlank())s.execute(sql);
            }
        }
        return ds;
    }
    private void grant(JdbcDataSource ds, AccountManagement.Actor actor) throws Exception {
        try (var c=ds.getConnection(); var s=c.prepareStatement("INSERT INTO msgflow_identity_account (tenant_id,login_name,subject_id,password_hash,enabled,record_version) VALUES (?,?,?,?,TRUE,0)")) {
            s.setString(1,actor.tenantId());s.setString(2,"admin-login");s.setString(3,actor.subjectId());s.setString(4,"test-hash");s.executeUpdate();
        }
        try (var c=ds.getConnection(); var s=c.prepareStatement("INSERT INTO msgflow_identity_account_administrator (issuer,tenant_id,subject_id,enabled) VALUES (?,?,?,TRUE)")) {
            s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,actor.subjectId());s.executeUpdate();
        }
    }
    @Test void authorizedAdminCreatesAndChangesOnlyTheirTenant() throws Exception {
        var ds=database(); grant(ds,alice); var repo=new JdbcCredentialRepository(ds); var hasher=new Pbkdf2PasswordHasher();
        var service=new AccountManagementService(repo,hasher,new JdbcAccountAdministrators(ds));
        service.create(alice,"employee","subject-1","initial-pass-123".toCharArray());
        var account=repo.find("tenant-a","employee").orElseThrow();
        assertTrue(hasher.verify("initial-pass-123".toCharArray(),account.passwordHash()));
        assertTrue(repo.find("tenant-b","employee").isEmpty());
        service.changePassword(alice,"employee",0,"different-pass-456".toCharArray());
        service.setEnabled(alice,"employee",1,false);
        assertFalse(repo.find("tenant-a","employee").orElseThrow().enabled());
        assertThrows(AccountConflictException.class, () -> service.setEnabled(alice,"employee",0,true));
        var other=new AccountManagement.Actor("https://identity.example", "tenant-b", "admin");
        assertThrows(SecurityException.class, () -> service.setEnabled(other,"employee",2,true));
        grant(ds,other);
        assertThrows(AccountConflictException.class, () -> service.setEnabled(other,"employee",2,true));
        assertFalse(repo.find("tenant-a","employee").orElseThrow().enabled());
        var wrongIssuer=new AccountManagement.Actor("https://other.example", "tenant-a", "admin");
        assertThrows(SecurityException.class, () -> service.setEnabled(wrongIssuer,"employee",2,true));
    }
    @Test void accountLookupRequiresCurrentAdministratorAndOnlyReturnsOwnTenant() throws Exception {
        var ds=database();grant(ds,alice);var roles=new JdbcAccountAdministrators(ds);
        var service=new AccountManagementService(new JdbcCredentialRepository(ds),new Pbkdf2PasswordHasher(),roles);
        service.create(alice,"member-login","member","initial-pass-123".toCharArray());
        assertTrue(service.canManage(alice));
        var found=service.findBySubject(alice,"member").orElseThrow();
        assertEquals("member-login",found.loginName());assertEquals("member",found.subjectId());assertTrue(found.enabled());assertEquals(0,found.version());
        assertTrue(service.findBySubject(alice,"unknown").isEmpty());
        var stranger=new AccountManagement.Actor(alice.issuer(),"tenant-b","admin");
        assertFalse(service.canManage(stranger));assertThrows(SecurityException.class,()->service.findBySubject(stranger,"member"));
        try(var c=ds.getConnection();var stmt=c.createStatement()){stmt.executeUpdate("UPDATE msgflow_identity_account_administrator SET enabled=FALSE");}
        assertThrows(SecurityException.class,()->service.findBySubject(alice,"member"));
    }
    @Test void deniedOrRevokedPermissionCannotCreateAccount() throws Exception {
        var ds=database(); grant(ds,alice); var repo=new JdbcCredentialRepository(ds);
        var delegate=new Pbkdf2PasswordHasher();
        PasswordHasher revoking=new PasswordHasher() {
            public String hash(char[] password) {
                String hash=delegate.hash(password);
                try (var c=ds.getConnection(); var s=c.createStatement()) {s.executeUpdate("UPDATE msgflow_identity_account_administrator SET enabled=FALSE");}
                catch(Exception e){throw new IllegalStateException(e);} return hash;
            }
            public boolean verify(char[] password,String hash){return delegate.verify(password,hash);}
        };
        var service=new AccountManagementService(repo,revoking,new JdbcAccountAdministrators(ds));
        assertThrows(SecurityException.class, () -> service.create(alice,"employee","subject","valid-pass-123".toCharArray()));
        assertTrue(repo.find("tenant-a","employee").isEmpty());
        assertThrows(SecurityException.class, () -> service.create(alice,"employee","subject","valid-pass-123".toCharArray()));
    }
    @Test void weakPasswordDoesNotWriteAccount() throws Exception {
        var ds=database();grant(ds,alice);var repo=new JdbcCredentialRepository(ds);
        var service=new AccountManagementService(repo,new Pbkdf2PasswordHasher(),new JdbcAccountAdministrators(ds));
        assertThrows(WeakCredentialException.class, () -> service.create(alice,"employee","subject","weak".toCharArray()));
        assertTrue(repo.find("tenant-a","employee").isEmpty());
    }
    @Test void rejectsUnprotectedAuthorizationAndMismatchedDataSources() throws Exception {
        var ds=database(); var other=database(); var repo=new JdbcCredentialRepository(ds);
        assertThrows(IllegalArgumentException.class, () -> new AccountManagementService(repo,new Pbkdf2PasswordHasher(),actor -> true));
        assertThrows(IllegalArgumentException.class, () -> new AccountManagementService(repo,new Pbkdf2PasswordHasher(),new JdbcAccountAdministrators(other)));
    }
    @Test void disabledAdministratorCannotManageAccounts() throws Exception {
        var ds=database();grant(ds,alice);var repo=new JdbcCredentialRepository(ds);
        try(var c=ds.getConnection(); var s=c.prepareStatement("UPDATE msgflow_identity_account SET enabled=FALSE WHERE tenant_id=? AND subject_id=?")) {
            s.setString(1,alice.tenantId());s.setString(2,alice.subjectId());assertEquals(1,s.executeUpdate());
        }
        var service=new AccountManagementService(repo,new Pbkdf2PasswordHasher(),new JdbcAccountAdministrators(ds));
        assertThrows(SecurityException.class, () -> service.create(alice,"employee","subject","valid-pass-123".toCharArray()));
        assertTrue(repo.find("tenant-a","employee").isEmpty());
    }
    @Test void revocationCommittedBeforeLockedWritePreventsTheChange() throws Exception {
        var ds=database();grant(ds,alice);var repo=new JdbcCredentialRepository(ds);
        var service=new AccountManagementService(repo,new Pbkdf2PasswordHasher(),new JdbcAccountAdministrators(ds));
        service.create(alice,"employee","subject","initial-pass-123".toCharArray());
        var executor=java.util.concurrent.Executors.newSingleThreadExecutor();
        try (var c=ds.getConnection(); var lock=c.prepareStatement("SELECT enabled FROM msgflow_identity_account_administrator WHERE issuer=? AND tenant_id=? AND subject_id=? FOR UPDATE")) {
            c.setAutoCommit(false);lock.setString(1,alice.issuer());lock.setString(2,alice.tenantId());lock.setString(3,alice.subjectId());
            try(var rows=lock.executeQuery()){assertTrue(rows.next());}
            var started=new java.util.concurrent.CountDownLatch(1);
            var future=executor.submit(() -> {started.countDown();service.setEnabled(alice,"employee",0,false);});
            assertTrue(started.await(2,java.util.concurrent.TimeUnit.SECONDS));
            assertThrows(java.util.concurrent.TimeoutException.class, () -> future.get(250,java.util.concurrent.TimeUnit.MILLISECONDS));
            try(var revoke=c.prepareStatement("UPDATE msgflow_identity_account_administrator SET enabled=FALSE WHERE issuer=? AND tenant_id=? AND subject_id=?")) {
                revoke.setString(1,alice.issuer());revoke.setString(2,alice.tenantId());revoke.setString(3,alice.subjectId());assertEquals(1,revoke.executeUpdate());
            }
            c.commit();
            var failed=assertThrows(java.util.concurrent.ExecutionException.class, () -> future.get(3,java.util.concurrent.TimeUnit.SECONDS));
            assertInstanceOf(SecurityException.class,failed.getCause());
            var current=repo.find("tenant-a","employee").orElseThrow();assertTrue(current.enabled());assertEquals(0,current.version());
        } finally { executor.shutdownNow(); }
    }
}
