package com.yunect.msgflow.im.easemob;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.EmployeeDirectory;
import java.net.URI;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.h2.jdbcx.JdbcDataSource;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JdbcEasemobAccountMappingTest {
    @Test void mysqlCandidateSchemaIsAvailableForIsolatedVerification() {
        assertNotNull(getClass().getResourceAsStream("/db/easemob/mysql/V1__account_mapping.sql"));
    }
    private final ChatIdentity alice=new ChatIdentity("https://identity.test","tenant-a","alice");
    private JdbcDataSource database() throws Exception {
        var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=ds.getConnection();var input=getClass().getResourceAsStream("/db/easemob/V1__account_mapping.sql")){
            assertNotNull(input);org.h2.tools.RunScript.execute(c,new java.io.InputStreamReader(input,java.nio.charset.StandardCharsets.UTF_8));
        }return ds;
    }
    private JdbcEasemobAccountMapping mapping(JdbcDataSource ds,EmployeeDirectory directory,String app) {
        return new JdbcEasemobAccountMapping(ds,directory,URI.create("https://example.test"),"org",app);
    }
    @Test void stableRandomMappingIsVisibleOnlyAfterRegistrationAndActiveCheck() throws Exception {
        var ds=database();var enabled=new AtomicBoolean(true);var directory=mock(EmployeeDirectory.class);
        when(directory.active(any())).thenAnswer(invocation->enabled.get());
        var store=mapping(ds,directory,"app");String user=store.reserve(alice);
        assertTrue(user.matches("m[0-9a-f]{32}"));assertFalse(user.contains("alice"));
        assertEquals(user,store.reserve(alice));assertTrue(store.find(alice).isEmpty());
        assertThrows(IllegalArgumentException.class,()->store.confirmRegistered(alice,"wrong"));
        store.confirmRegistered(alice,user);store.confirmRegistered(alice,user);assertEquals(Optional.of(user),store.find(alice));
        enabled.set(false);assertTrue(store.find(alice).isEmpty());assertThrows(IllegalStateException.class,()->store.reserve(alice));
        enabled.set(true);assertEquals(Optional.of(user),mapping(ds,directory,"app").find(alice));
    }
    @Test void isolatesIssuerTenantSubjectAndProviderApplication() throws Exception {
        var ds=database();var directory=mock(EmployeeDirectory.class);when(directory.active(any())).thenReturn(true);
        var store=mapping(ds,directory,"app");var other=mapping(ds,directory,"otherapp");
        var identities=List.of(alice,new ChatIdentity("https://identity.test","tenant-b","alice"),
            new ChatIdentity("https://other.test","tenant-a","alice"),new ChatIdentity("https://identity.test","tenant-a","ALICE"));
        var usernames=new HashSet<String>();for(var identity:identities)usernames.add(store.reserve(identity));usernames.add(other.reserve(alice));
        assertEquals(5,usernames.size());
    }
    @Test void concurrentReservationsConvergeOnOneAccount() throws Exception {
        var ds=database();var directory=mock(EmployeeDirectory.class);when(directory.active(any())).thenReturn(true);
        var store=mapping(ds,directory,"app");var pool=Executors.newFixedThreadPool(8);var ready=new CountDownLatch(8);var go=new CountDownLatch(1);
        try {var tasks=new ArrayList<Future<String>>();for(int i=0;i<8;i++)tasks.add(pool.submit(()->{ready.countDown();go.await();return store.reserve(alice);}));
            assertTrue(ready.await(3,TimeUnit.SECONDS));go.countDown();var names=new HashSet<String>();for(var task:tasks)names.add(task.get(5,TimeUnit.SECONDS));assertEquals(1,names.size());
        }finally{pool.shutdownNow();}
    }
    @Test void repeatedConfirmationWorksWhenDriverReportsOnlyChangedRows() throws Exception {
        var ds=mock(DataSource.class);var connection=mock(Connection.class);var update=mock(PreparedStatement.class);
        var select=mock(PreparedStatement.class);var rows=mock(ResultSet.class);var directory=mock(EmployeeDirectory.class);
        when(directory.active(alice)).thenReturn(true);when(ds.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(startsWith("UPDATE"))).thenReturn(update);when(update.executeUpdate()).thenReturn(0);
        when(connection.prepareStatement(startsWith("SELECT"))).thenReturn(select);when(select.executeQuery()).thenReturn(rows);
        when(rows.next()).thenReturn(true,false);when(rows.getString(1)).thenReturn("m0123456789abcdef0123456789abcdef");when(rows.getBoolean(2)).thenReturn(true);
        var store=new JdbcEasemobAccountMapping(ds,directory,URI.create("https://example.test"),"org","app");
        assertDoesNotThrow(()->store.confirmRegistered(alice,"m0123456789abcdef0123456789abcdef"));
    }
}
