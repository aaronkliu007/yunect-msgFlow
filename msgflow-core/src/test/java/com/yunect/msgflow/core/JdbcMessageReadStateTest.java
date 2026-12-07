package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class JdbcMessageReadStateTest {
 @Test void readPositionIsAuthorizedMonotonicAndScopedToMembershipPeriod() throws Exception {
  var db=new JdbcDataSource();db.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
  try(var c=db.getConnection()){
   for(String f:new String[]{"V1__message_read_model.sql","V8__message_read_state.sql"})try(var in=getClass().getResourceAsStream("/db/core/"+f)){assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}
   try(var s=c.createStatement()){
    s.execute("INSERT INTO msgflow_core_membership VALUES ('https://id.test','t','room','alice',TIMESTAMP '2026-01-02 00:00:00',FALSE,TRUE),('https://id.test','t','room','bob',TIMESTAMP '2026-01-02 00:00:00',FALSE,TRUE)");
    s.execute("INSERT INTO msgflow_core_message VALUES ('https://id.test','t','room','old',TIMESTAMP '2026-01-01 00:00:00','old','bob'),('https://id.test','t','room','a',TIMESTAMP '2026-01-03 00:00:00','a','bob'),('https://id.test','t','room','b',TIMESTAMP '2026-01-03 00:00:00','b','bob'),('https://id.test','t','room','own',TIMESTAMP '2026-01-04 00:00:00','own','alice'),('https://id.test','t','room','new',TIMESTAMP '2026-01-05 00:00:00','new','bob')");
   }
  }
  var state=new JdbcMessageReadState(db,false);var alice=new ChatIdentity("https://id.test","t","alice");var bob=new ChatIdentity("https://id.test","t","bob");var other=new ChatIdentity("https://id.test","t","other");
  assertEquals(3,state.unreadCount(alice,"room").orElseThrow());assertEquals(java.util.Map.of("room",3L),state.unreadCounts(alice,java.util.List.of("room","unknown")));assertThrows(IllegalArgumentException.class,()->state.unreadCounts(alice,java.util.List.of("room","room")));assertTrue(state.unreadCount(other,"room").isEmpty());assertFalse(state.markRead(alice,"room","old"));
  assertTrue(state.markRead(alice,"room","b"));assertEquals(1,state.unreadCount(alice,"room").orElseThrow());assertTrue(state.markRead(alice,"room","a"));assertEquals(1,state.unreadCount(alice,"room").orElseThrow());assertFalse(state.markRead(other,"room","new"));
  assertEquals(1,state.unreadCount(bob,"room").orElseThrow());
  try(var c=db.getConnection();var s=c.createStatement()){s.execute("UPDATE msgflow_core_membership SET active=FALSE WHERE subject_id='alice'");}
  assertTrue(state.unreadCount(alice,"room").isEmpty());assertFalse(state.markRead(alice,"room","new"));
  try(var c=db.getConnection();var s=c.createStatement()){s.execute("UPDATE msgflow_core_membership SET active=TRUE,joined_at=TIMESTAMP '2026-01-05 00:00:00' WHERE subject_id='alice'");}
  assertEquals(1,state.unreadCount(alice,"room").orElseThrow());assertTrue(state.markRead(alice,"room","new"));assertEquals(0,state.unreadCount(alice,"room").orElseThrow());
 }
}
