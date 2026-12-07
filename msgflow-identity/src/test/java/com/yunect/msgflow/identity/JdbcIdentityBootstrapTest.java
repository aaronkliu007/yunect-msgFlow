package com.yunect.msgflow.identity;

import com.yunect.msgflow.identity.api.AccountManagement;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.yunect.foundation.security.Pbkdf2PasswordHasher;
import static org.junit.jupiter.api.Assertions.*;

class JdbcIdentityBootstrapTest {
    private final AccountManagement.Actor admin=new AccountManagement.Actor("https://identity.example","tenant","subject");
    private JdbcDataSource database() throws Exception {
        var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        for(String name:new String[]{"V1__account.sql","V2__account_audit.sql","V3__account_administrator.sql","V4__bootstrap.sql"}) {
            try(var c=ds.getConnection();var s=c.createStatement();var in=getClass().getResourceAsStream("/db/identity/"+name)) {
                assertNotNull(in);for(String sql:new String(in.readAllBytes(),StandardCharsets.UTF_8).split(";")) if(!sql.isBlank())s.execute(sql);
            }
        }
        return ds;
    }
    @Test void createsAccountAdministratorAndAuditOnce() throws Exception {
        var ds=database();var hasher=new Pbkdf2PasswordHasher();var bootstrap=new JdbcIdentityBootstrap(ds,hasher);
        bootstrap.create(admin,"admin-login","initial-pass-123".toCharArray());
        assertTrue(new JdbcAccountAdministrators(ds).canManage(admin));
        var authentication=new AccountAuthenticationService(new JdbcCredentialRepository(ds),hasher,hasher.hash("dummy-password-123".toCharArray()));
        assertEquals("subject",authentication.authenticate("tenant","admin-login","initial-pass-123".toCharArray()).orElseThrow().subjectId());
        assertThrows(IllegalStateException.class,()->bootstrap.create(admin,"admin-login","different-pass-123".toCharArray()));
        try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT action,actor_subject FROM msgflow_identity_account_audit")) {
            assertTrue(r.next());assertEquals("BOOTSTRAP",r.getString(1));assertEquals("subject",r.getString(2));assertFalse(r.next());
        }
    }
    @Test void existingAccountOrAuditFailurePreventsPartialBootstrap() throws Exception {
        var existing=database();
        try(var c=existing.getConnection();var s=c.createStatement()){s.executeUpdate("INSERT INTO msgflow_identity_account VALUES ('tenant','existing','existing','hash',TRUE,0)");}
        var bootstrap=new JdbcIdentityBootstrap(existing,new Pbkdf2PasswordHasher());
        assertThrows(IllegalStateException.class,()->bootstrap.create(admin,"admin-login","initial-pass-123".toCharArray()));
        assertTrue(new JdbcCredentialRepository(existing).find("tenant","admin-login").isEmpty());
        var broken=database();try(var c=broken.getConnection();var s=c.createStatement()){s.execute("DROP TABLE msgflow_identity_account_audit");}
        assertThrows(IllegalStateException.class,()->new JdbcIdentityBootstrap(broken,new Pbkdf2PasswordHasher()).create(admin,"admin-login","initial-pass-123".toCharArray()));
        assertTrue(new JdbcCredentialRepository(broken).find("tenant","admin-login").isEmpty());
        assertFalse(new JdbcAccountAdministrators(broken).canManage(admin));
        try(var c=broken.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT sealed FROM msgflow_identity_bootstrap WHERE lock_id=1")){assertTrue(r.next());assertFalse(r.getBoolean(1));}
    }
    @Test void concurrentBootstrapAllowsOnlyOneWinner() throws Exception {
        var ds=database();var bootstrap=new JdbcIdentityBootstrap(ds,new Pbkdf2PasswordHasher());var ready=new CountDownLatch(1);
        var pool=Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->{ready.await();try{bootstrap.create(admin,"first","initial-pass-123".toCharArray());return true;}catch(IllegalStateException rejected){return false;}});
            var b=pool.submit(()->{ready.await();try{bootstrap.create(admin,"second","initial-pass-123".toCharArray());return true;}catch(IllegalStateException rejected){return false;}});
            ready.countDown();assertNotEquals(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS));
            try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT COUNT(*) FROM msgflow_identity_account")){assertTrue(r.next());assertEquals(1,r.getInt(1));}
        } finally {pool.shutdownNow();}
    }
}
