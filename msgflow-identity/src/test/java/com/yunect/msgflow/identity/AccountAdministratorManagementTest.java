package com.yunect.msgflow.identity;

import com.yunect.msgflow.identity.api.AccountManagement;
import com.yunect.msgflow.identity.api.LastAccountAdministratorException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.yunect.foundation.security.Pbkdf2PasswordHasher;
import static org.junit.jupiter.api.Assertions.*;

class AccountAdministratorManagementTest {
    private final AccountManagement.Actor first=new AccountManagement.Actor("https://identity.example","tenant","first");
    private final AccountManagement.Actor second=new AccountManagement.Actor("https://identity.example","tenant","second");
    private JdbcDataSource database() throws Exception {
        var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        for(String name:new String[]{"V1__account.sql","V2__account_audit.sql","V3__account_administrator.sql","V4__bootstrap.sql"})
            try(var c=ds.getConnection();var s=c.createStatement();var in=getClass().getResourceAsStream("/db/identity/"+name)) {
                assertNotNull(in);for(String sql:new String(in.readAllBytes(),StandardCharsets.UTF_8).split(";"))if(!sql.isBlank())s.execute(sql);
            }
        new JdbcIdentityBootstrap(ds,new Pbkdf2PasswordHasher()).create(first,"first-login","first-pass-123".toCharArray());
        return ds;
    }
    @Test void roleChangesAreAuditedAndLastAdministratorIsProtected() throws Exception {
        var ds=database();var roles=new JdbcAccountAdministrators(ds);
        var accounts=new AccountManagementService(new JdbcCredentialRepository(ds),new Pbkdf2PasswordHasher(),roles);
        assertThrows(LastAccountAdministratorException.class,()->roles.set(first,"first",false));
        assertThrows(LastAccountAdministratorException.class,()->accounts.setEnabled(first,"first-login",0,false));
        accounts.create(first,"second-login","second","second-pass-123".toCharArray());
        roles.set(first,"second",true);assertTrue(roles.canManage(second));
        roles.set(first,"first",false);assertFalse(roles.canManage(first));
        assertThrows(LastAccountAdministratorException.class,()->roles.set(second,"second",false));
        try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT COUNT(*) FROM msgflow_identity_account_audit WHERE action IN ('ADMIN_GRANTED','ADMIN_REVOKED')")){assertTrue(r.next());assertEquals(2,r.getInt(1));}
    }
    @Test void unknownTenantOrInactiveTargetCannotGainRoleAndAuditFailureRollsBack() throws Exception {
        var ds=database();var roles=new JdbcAccountAdministrators(ds);
        var accounts=new AccountManagementService(new JdbcCredentialRepository(ds),new Pbkdf2PasswordHasher(),roles);
        assertThrows(IllegalArgumentException.class,()->roles.set(first,"missing",true));
        var foreign=new AccountManagement.Actor(first.issuer(),"other",first.subjectId());
        assertThrows(SecurityException.class,()->roles.set(foreign,"second",true));
        accounts.create(first,"second-login","second","second-pass-123".toCharArray());
        accounts.setEnabled(first,"second-login",0,false);
        assertThrows(IllegalArgumentException.class,()->roles.set(first,"second",true));
        accounts.setEnabled(first,"second-login",1,true);
        try(var c=ds.getConnection();var s=c.createStatement()){s.execute("DROP TABLE msgflow_identity_account_audit");}
        assertThrows(IllegalStateException.class,()->roles.set(first,"second",true));assertFalse(roles.canManage(second));
    }
    @Test void concurrentSelfDisableKeepsOneAdministrator() throws Exception {
        var ds=database();var roles=new JdbcAccountAdministrators(ds);
        var accounts=new AccountManagementService(new JdbcCredentialRepository(ds),new Pbkdf2PasswordHasher(),roles);
        accounts.create(first,"second-login","second","second-pass-123".toCharArray());roles.set(first,"second",true);
        var latch=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->{latch.await();try{accounts.setEnabled(first,"first-login",0,false);return true;}catch(LastAccountAdministratorException denied){return false;}});
            var b=pool.submit(()->{latch.await();try{accounts.setEnabled(second,"second-login",0,false);return true;}catch(LastAccountAdministratorException denied){return false;}});
            latch.countDown();assertNotEquals(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS));
            assertNotEquals(roles.canManage(first),roles.canManage(second));
        } finally {pool.shutdownNow();}
    }
    @Test void disablingAccountCannotRemoveAnotherIssuersLastAdministrator() throws Exception {
        var ds=database();var roles=new JdbcAccountAdministrators(ds);
        var accounts=new AccountManagementService(new JdbcCredentialRepository(ds),new Pbkdf2PasswordHasher(),roles);
        accounts.create(first,"second-login","second","second-pass-123".toCharArray());
        try(var c=ds.getConnection();var s=c.prepareStatement("INSERT INTO msgflow_identity_account_administrator (issuer,tenant_id,subject_id,enabled) VALUES (?,?,?,TRUE)")) {
            s.setString(1,"https://other.example");s.setString(2,"tenant");s.setString(3,"second");s.executeUpdate();
        }
        assertThrows(LastAccountAdministratorException.class,()->accounts.setEnabled(first,"second-login",0,false));
        assertTrue(new JdbcCredentialRepository(ds).find("tenant","second-login").orElseThrow().enabled());
    }
}
