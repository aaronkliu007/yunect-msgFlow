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
 @Test void unreadConversationPagesRespectCurrentMembershipAndReadPosition() throws Exception {
  var db=new JdbcDataSource();db.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
  try(var c=db.getConnection()){
   for(String f:new String[]{"V1__message_read_model.sql","V8__message_read_state.sql"})try(var in=getClass().getResourceAsStream("/db/core/"+f)){RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}
   try(var s=c.createStatement()){
    s.execute("INSERT INTO msgflow_core_membership VALUES ('https://id.test','t','a','alice',TIMESTAMP '2026-01-02 00:00:00',FALSE,TRUE),('https://id.test','t','b','alice',TIMESTAMP '2026-01-02 00:00:00',FALSE,TRUE),('https://id.test','t','c','alice',TIMESTAMP '2026-01-02 00:00:00',FALSE,TRUE),('https://id.test','t','secret','alice',TIMESTAMP '2026-01-02 00:00:00',FALSE,FALSE)");
    s.execute("INSERT INTO msgflow_core_message VALUES ('https://id.test','t','a','a1',TIMESTAMP '2026-01-05 00:00:00','hello','bob'),('https://id.test','t','a','a2',TIMESTAMP '2026-01-06 00:00:00','new','bob'),('https://id.test','t','b','b1',TIMESTAMP '2026-01-06 00:00:00','new','bob'),('https://id.test','t','c','c1',TIMESTAMP '2026-01-04 00:00:00','new','bob'),('https://id.test','t','secret','s1',TIMESTAMP '2026-01-07 00:00:00','secret','bob')");
   }
  }
  var state=new JdbcMessageReadState(db,false);var alice=new ChatIdentity("https://id.test","t","alice");
  var first=state.unreadConversations(alice,2,null,null);assertEquals(java.util.List.of("a","b"),first.stream().map(x->x.conversationId()).toList());assertEquals(2,first.get(0).count());
  var second=state.unreadConversations(alice,2,first.get(1).latestAt(),first.get(1).conversationId());assertEquals(java.util.List.of("c"),second.stream().map(x->x.conversationId()).toList());
  assertTrue(state.markRead(alice,"a","a2"));assertEquals(java.util.List.of("b","c"),state.unreadConversations(alice,10,null,null).stream().map(x->x.conversationId()).toList());
  try(var c=db.getConnection();var s=c.createStatement()){s.execute("UPDATE msgflow_core_membership SET active=FALSE WHERE subject_id='alice' AND conversation_id='b'");}
  assertEquals(java.util.List.of("c"),state.unreadConversations(alice,10,null,null).stream().map(x->x.conversationId()).toList());
  assertThrows(IllegalArgumentException.class,()->state.unreadConversations(alice,0,null,null));assertThrows(IllegalArgumentException.class,()->state.unreadConversations(alice,10,null,"c"));
 }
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
