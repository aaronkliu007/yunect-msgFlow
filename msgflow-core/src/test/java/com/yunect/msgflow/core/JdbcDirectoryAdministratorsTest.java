package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.EmployeeDirectory;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class JdbcDirectoryAdministratorsTest {
    @Test void productRolesAreManagedLocallyAndNeverCrossTenant() throws Exception {
        var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=ds.getConnection()) {for(var path:List.of("/db/core/V3__employee_directory.sql","/db/core/V4__directory_roles.sql","/db/core/V5__directory_audit.sql"))
            try(var in=getClass().getResourceAsStream(path)){assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}}
        var bootstrap=new ChatIdentity("https://id.test","tenant","bootstrap");var alice=new ChatIdentity("https://id.test","tenant","alice");
        var roles=new JdbcDirectoryAdministrators(ds,actor->true,actor->actor.equals(bootstrap));var directory=new JdbcEmployeeDirectory(ds,roles);
        directory.save(bootstrap,new EmployeeDirectory.Employee("alice","Alice","研发",true,0));
        assertFalse(roles.canManage(alice));assertThrows(SecurityException.class,()->roles.set(alice,"alice",true));
        roles.set(bootstrap,"alice",true);assertTrue(roles.canManage(alice));assertTrue(roles.status(bootstrap,"alice").assigned());
        assertTrue(roles.status(bootstrap,"bootstrap").bootstrap());
        assertThrows(IllegalArgumentException.class,()->roles.set(bootstrap,"bootstrap",false));
        assertFalse(roles.canManage(new ChatIdentity("https://id.test","other","alice")));
        directory.save(alice,new EmployeeDirectory.Employee("alice","Alice","研发",false,1));
        assertFalse(roles.canManage(alice));assertThrows(SecurityException.class,()->directory.save(alice,new EmployeeDirectory.Employee("other","Other","",true,0)));
        directory.save(bootstrap,new EmployeeDirectory.Employee("alice","Alice","研发",true,2));assertTrue(roles.canManage(alice));
        roles.set(bootstrap,"alice",false);assertFalse(roles.canManage(alice));assertFalse(roles.status(bootstrap,"alice").assigned());
        directory.save(bootstrap,new EmployeeDirectory.Employee("bootstrap","Owner","研发",true,0));
        directory.save(bootstrap,new EmployeeDirectory.Employee("bootstrap","Owner","研发",false,1));
        assertFalse(roles.canManage(bootstrap));assertThrows(SecurityException.class,()->roles.set(bootstrap,"alice",true));
        try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT COUNT(*) FROM msgflow_core_directory_audit WHERE action IN ('DIRECTORY_ADMIN_GRANTED','DIRECTORY_ADMIN_REVOKED')")){assertTrue(r.next());assertEquals(2,r.getInt(1));}
    }
}
