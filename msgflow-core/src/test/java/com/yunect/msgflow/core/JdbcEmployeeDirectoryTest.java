package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.EmployeeDirectory;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class JdbcEmployeeDirectoryTest {
    private final ChatIdentity admin=new ChatIdentity("https://id.test","tenant","admin");
    private final ChatIdentity alice=new ChatIdentity("https://id.test","tenant","alice");
    private final ChatIdentity bob=new ChatIdentity("https://id.test","tenant","bob");
    private final AtomicBoolean mayManage=new AtomicBoolean(true);
    private JdbcDataSource dataSource;private JdbcEmployeeDirectory directory;
    @BeforeEach void setup() throws Exception {
        dataSource=new JdbcDataSource();dataSource.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=dataSource.getConnection()){for(var path:java.util.List.of("/db/core/V3__employee_directory.sql","/db/core/V5__directory_audit.sql"))try(var in=getClass().getResourceAsStream(path)){assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}}
        directory=new JdbcEmployeeDirectory(dataSource,actor->actor.equals(admin)&&mayManage.get());
    }
    @Test void onlyDirectoryAdminsCanMaintainEmployeesAndVersionConflictsDoNotOverwrite() throws Exception {
        var input=new EmployeeDirectory.Employee("alice","小王","研发中心",true,0);
        assertThrows(SecurityException.class,()->directory.save(alice,input));
        var saved=directory.save(admin,input);assertEquals(1,saved.version());
        assertThrows(IllegalStateException.class,()->directory.save(admin,input));
        var changed=directory.save(admin,new EmployeeDirectory.Employee("alice","小王","测试中心",true,1));assertEquals(2,changed.version());
        mayManage.set(false);assertThrows(SecurityException.class,()->directory.save(admin,new EmployeeDirectory.Employee("alice","小王","研发",true,2)));
        try(var c=dataSource.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT actor_subject,target_subject,action FROM msgflow_core_directory_audit ORDER BY occurred_at")) {
            assertTrue(r.next());assertEquals("admin",r.getString(1));assertEquals("alice",r.getString(2));assertTrue(r.getString(3).startsWith("EMPLOYEE_"));
            assertTrue(r.next());assertFalse(r.next());
        }
    }
    @Test void searchAndEligibilityAreLimitedToEnabledEmployeesWithinCurrentTenant() {
        directory.save(admin,new EmployeeDirectory.Employee("alice","小王","研发中心",true,0));
        directory.save(admin,new EmployeeDirectory.Employee("bob","小李","研发中心",true,0));
        directory.save(admin,new EmployeeDirectory.Employee("carol","小陈","研发中心",false,0));
        var page=directory.search(alice,"研发",null);assertEquals(1,page.items().size());assertEquals("bob",page.items().getFirst().subjectId());
        assertTrue(directory.canContact(alice,"bob"));assertFalse(directory.canContact(alice,"carol"));
        assertFalse(directory.canContact(new ChatIdentity(alice.issuer(),"other","alice"),"bob"));
        directory.save(admin,new EmployeeDirectory.Employee("bob","小李","研发中心",false,1));
        assertFalse(directory.canContact(alice,"bob"));assertTrue(directory.search(alice,"研发",null).items().isEmpty());
        assertThrows(SecurityException.class,()->directory.search(bob,"研发",null));
    }
    @Test void disablesAndSearchTreatWildcardCharactersAsLiterals() {
        directory.save(admin,new EmployeeDirectory.Employee("alice","小王","研发",true,0));
        directory.save(admin,new EmployeeDirectory.Employee("bob","100%真实","研发",true,0));
        directory.save(admin,new EmployeeDirectory.Employee("carol","100其他","研发",true,0));
        assertEquals(java.util.List.of("bob"),directory.search(alice,"100%",null).items().stream().map(x->x.subjectId()).toList());
    }
    @Test void auditFailureRollsBackEmployeeChange() throws Exception {
        try(var c=dataSource.getConnection();var s=c.createStatement()){s.execute("DROP TABLE msgflow_core_directory_audit");}
        assertThrows(IllegalStateException.class,()->directory.save(admin,new EmployeeDirectory.Employee("alice","Alice","研发",true,0)));
        assertTrue(directory.find(admin,"alice").isEmpty());
    }
    @Test void administrativeListingIncludesDisabledPeopleOnlyForAuthorizedTenant() {
        directory.save(admin,new EmployeeDirectory.Employee("alice","小王","研发",true,0));
        directory.save(admin,new EmployeeDirectory.Employee("bob","小李","研发",false,0));
        var page=directory.list(admin,"研发",null);assertEquals(2,page.items().size());
        assertEquals(1,directory.find(admin,"bob").orElseThrow().version());assertTrue(directory.find(admin,"missing").isEmpty());
        assertFalse(page.items().stream().filter(e->e.subjectId().equals("bob")).findFirst().orElseThrow().enabled());
        assertThrows(SecurityException.class,()->directory.list(alice,"研发",null));
        assertThrows(SecurityException.class,()->directory.find(alice,"bob"));
        assertThrows(SecurityException.class,()->directory.list(new ChatIdentity(admin.issuer(),"other","admin"),"研发",null));
    }
}
