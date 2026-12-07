package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.EmployeeDirectory;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DirectoryMessageAuthorizationTest {
    @Test void disabledEmployeeImmediatelyLosesMessageAccessAndCannotBeReadded() throws Exception {
        var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=ds.getConnection()) {for(var path:List.of("/db/core/V1__message_read_model.sql","/db/core/V2__direct_conversation.sql","/db/core/V3__employee_directory.sql","/db/core/V5__directory_audit.sql"))
            try(var in=getClass().getResourceAsStream(path)){assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}}
        var admin=new ChatIdentity("https://id.test","t","admin");var alice=new ChatIdentity("https://id.test","t","alice");var bob=new ChatIdentity("https://id.test","t","bob");
        var directory=new JdbcEmployeeDirectory(ds,a->a.equals(admin));
        directory.save(admin,new EmployeeDirectory.Employee("alice","Alice","研发",true,0));directory.save(admin,new EmployeeDirectory.Employee("bob","Bob","研发",true,0));
        var chats=new JdbcDirectConversations(ds,directory,Clock.systemUTC(),true);var id=chats.open(alice,"bob").orElseThrow();
        assertEquals("Bob",chats.describe(alice,id).orElseThrow().displayName());
        assertEquals("Alice",chats.describe(bob,id).orElseThrow().displayName());
        assertTrue(chats.describe(new ChatIdentity("https://id.test","other","alice"),id).isEmpty());
        var writer=new JdbcMessageWriter(ds,Clock.systemUTC(),true);var reader=new JdbcMessageAccess(ds,true);
        assertTrue(writer.send(alice,id,"m","secret").isPresent());assertEquals("secret",reader.readVisiblePreview(bob,id,"m").orElseThrow());
        directory.save(admin,new EmployeeDirectory.Employee("bob","Bob","研发",false,1));
        assertFalse(chats.describe(alice,id).orElseThrow().enabled());assertTrue(chats.describe(bob,id).isEmpty());
        assertTrue(reader.readVisiblePreview(bob,id,"m").isEmpty());assertTrue(reader.listJoinedConversations(bob,20,null).isEmpty());
        assertTrue(reader.listVisibleMessages(bob,id,20,null).isEmpty());assertTrue(writer.send(bob,id,"m2","new").isEmpty());
        assertTrue(chats.open(alice,"bob").isEmpty());assertTrue(chats.open(bob,"alice").isEmpty());
        assertEquals("secret",reader.readVisiblePreview(alice,id,"m").orElseThrow());
    }
    @Test void senderNamesAreLimitedToVisibleMessagesAndKeepDisabledSenderIdentity() throws Exception {
        var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=ds.getConnection()){for(var path:List.of("/db/core/V1__message_read_model.sql","/db/core/V3__employee_directory.sql"))try(var in=getClass().getResourceAsStream(path)){RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}try(var s=c.createStatement()){
          s.execute("INSERT INTO msgflow_core_employee VALUES ('https://id.test','t','alice','小艾','研发',TRUE,1),('https://id.test','t','bob','小波','研发',FALSE,1),('https://id.test','t','hidden','隐藏姓名','研发',TRUE,1)");
          s.execute("INSERT INTO msgflow_core_membership VALUES ('https://id.test','t','room','alice',TIMESTAMP '2026-01-02 00:00:00',FALSE,TRUE),('https://id.test','t','room','bob',TIMESTAMP '2026-01-01 00:00:00',FALSE,FALSE)");
          s.execute("INSERT INTO msgflow_core_message VALUES ('https://id.test','t','room','1',TIMESTAMP '2026-01-03 00:00:00','message','bob'),('https://id.test','t','room','2',TIMESTAMP '2026-01-01 00:00:00','hidden','hidden')");
        }}
        var access=new JdbcMessageAccess(ds,true);var alice=new ChatIdentity("https://id.test","t","alice");var result=access.visibleSenders(alice,"room",List.of("bob","hidden"));
        assertEquals(1,result.size());assertEquals("小波",result.getFirst().displayName());assertFalse(result.getFirst().enabled());
        assertTrue(access.visibleSenders(new ChatIdentity(alice.issuer(),"t","bob"),"room",List.of("bob")).isEmpty());
        try(var c=ds.getConnection();var s=c.createStatement()){s.execute("UPDATE msgflow_core_employee SET enabled=FALSE WHERE subject_id='alice'");}
        assertTrue(access.visibleSenders(alice,"room",List.of("bob")).isEmpty());
    }
}
