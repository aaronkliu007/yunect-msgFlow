package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.MessageConflictException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class JdbcMessageMentionsTest {
 @Test void mentionsAreAtomicIdempotentAndVisibilityFollowsCurrentMembership() throws Exception {
  var db=new JdbcDataSource();db.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
  try(var c=db.getConnection()){
   for(String f:List.of("V1__message_read_model.sql","V7__group_conversation.sql","V8__message_read_state.sql","V9__message_order.sql","V10__message_reply.sql","V11__message_mentions.sql"))try(var in=getClass().getResourceAsStream("/db/core/"+f)){assertNotNull(in,f);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}
   try(var s=c.createStatement()){
    s.execute("INSERT INTO msgflow_core_group VALUES ('https://id.test','tenant','group','Test','alice')");
    s.execute("INSERT INTO msgflow_core_membership VALUES ('https://id.test','tenant','group','alice',TIMESTAMP '2026-01-01 00:00:00',FALSE,TRUE),('https://id.test','tenant','group','bob',TIMESTAMP '2026-01-01 00:00:00',FALSE,TRUE),('https://id.test','tenant','group','eve',TIMESTAMP '2026-01-01 00:00:00',FALSE,FALSE)");
   }
  }
  var alice=new ChatIdentity("https://id.test","tenant","alice");var bob=new ChatIdentity(alice.issuer(),alice.tenantId(),"bob");var eve=new ChatIdentity(alice.issuer(),alice.tenantId(),"eve");var other=new ChatIdentity(alice.issuer(),"other","bob");
  var writer=new JdbcMessageWriter(db,Clock.fixed(Instant.parse("2026-01-02T00:00:00Z"),ZoneOffset.UTC),false,false,true,true,true);
  var a=writer.sendMention(alice,"group","m1","Please review",null,List.of("bob")).orElseThrow();assertEquals(a,writer.sendMention(alice,"group","m1","Please review",null,List.of("bob")).orElseThrow());
  assertThrows(MessageConflictException.class,()->writer.sendMention(alice,"group","m1","Please review",null,List.of()));
  assertTrue(writer.sendMention(alice,"group","denied","secret",null,List.of("eve")).isEmpty());assertTrue(writer.sendMention(eve,"group","bad","secret",null,List.of("bob")).isEmpty());
  assertThrows(IllegalArgumentException.class,()->writer.sendMention(alice,"group","duplicate","secret",null,List.of("bob","bob")));
  var inbox=new JdbcMessageMentions(db,false);var notices=inbox.list(bob,20,null);assertEquals(1,notices.size());assertEquals(1,inbox.unreadCount(bob));assertEquals(0,inbox.unreadCount(eve));assertEquals("m1",notices.getFirst().messageId());assertFalse(notices.getFirst().read());assertTrue(inbox.list(eve,20,null).isEmpty());assertTrue(inbox.list(other,20,null).isEmpty());
  assertTrue(new JdbcMessageReadState(db,false).markRead(bob,"group","m1"));assertTrue(inbox.list(bob,20,null).getFirst().read());assertEquals(0,inbox.unreadCount(bob));
  try(var c=db.getConnection();var s=c.createStatement()){s.execute("UPDATE msgflow_core_membership SET active=FALSE WHERE subject_id='bob'");}
  assertTrue(inbox.list(bob,20,null).isEmpty());assertEquals(0,inbox.unreadCount(bob));
  try(var c=db.getConnection();var s=c.createStatement()){s.execute("UPDATE msgflow_core_membership SET active=TRUE,joined_at=TIMESTAMP '2026-01-03 00:00:00' WHERE subject_id='bob'");}
  assertTrue(inbox.list(bob,20,null).isEmpty());
  try(var c=db.getConnection();var s=c.createStatement();var rows=s.executeQuery("SELECT COUNT(*) FROM msgflow_core_message")){rows.next();assertEquals(1,rows.getInt(1));}
 }
 @Test void pagesUseStableCursorAndReplyRemainsIdempotent() throws Exception {
  var db=new JdbcDataSource();db.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
  try(var c=db.getConnection()){
   for(String f:List.of("V1__message_read_model.sql","V7__group_conversation.sql","V8__message_read_state.sql","V9__message_order.sql","V10__message_reply.sql","V11__message_mentions.sql"))try(var in=getClass().getResourceAsStream("/db/core/"+f)){RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}
   try(var s=c.createStatement()){s.execute("INSERT INTO msgflow_core_group VALUES ('https://id.test','t','g','Group','a')");s.execute("INSERT INTO msgflow_core_membership VALUES ('https://id.test','t','g','a',TIMESTAMP '2026-01-01 00:00:00',FALSE,TRUE),('https://id.test','t','g','b',TIMESTAMP '2026-01-01 00:00:00',FALSE,TRUE)");}
  }
  var a=new ChatIdentity("https://id.test","t","a");var b=new ChatIdentity("https://id.test","t","b");var w=new JdbcMessageWriter(db,Clock.fixed(Instant.parse("2026-01-02T00:00:00Z"),ZoneOffset.UTC),false,false,true,true,true);w.send(a,"g","original","source").orElseThrow();
  for(String id:List.of("1","2","3"))w.sendMention(a,"g",id,"reply", "original",List.of("b")).orElseThrow();
  assertThrows(MessageConflictException.class,()->w.sendMention(a,"g","1","reply",null,List.of("b")));
  var inbox=new JdbcMessageMentions(db,false);assertEquals(3,inbox.unreadCount(b));var first=inbox.list(b,2,null);assertEquals(List.of("3","2"),first.stream().map(x->x.messageId()).toList());var last=first.getLast();var next=inbox.list(b,2,new com.yunect.msgflow.core.api.MessageMentions.Cursor(last.createdAt(),last.conversationId(),last.messageId()));assertEquals(List.of("1"),next.stream().map(x->x.messageId()).toList());
  assertThrows(IllegalArgumentException.class,()->inbox.list(b,0,null));
 }
 @Test void missingMentionTableRollsBackMessage() throws Exception {
  var db=new JdbcDataSource();db.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
  try(var c=db.getConnection()){
   for(String f:List.of("V1__message_read_model.sql","V7__group_conversation.sql"))try(var in=getClass().getResourceAsStream("/db/core/"+f)){RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}
   try(var s=c.createStatement()){s.execute("INSERT INTO msgflow_core_group VALUES ('https://id.test','t','g','Group','a')");s.execute("INSERT INTO msgflow_core_membership VALUES ('https://id.test','t','g','a',TIMESTAMP '2026-01-01 00:00:00',FALSE,TRUE),('https://id.test','t','g','b',TIMESTAMP '2026-01-01 00:00:00',FALSE,TRUE)");}
  }
  var a=new ChatIdentity("https://id.test","t","a");var w=new JdbcMessageWriter(db,Clock.fixed(Instant.parse("2026-01-02T00:00:00Z"),ZoneOffset.UTC),false,false,false,false,true);
  assertThrows(IllegalStateException.class,()->w.sendMention(a,"g","m","hello",null,List.of("b")));assertTrue(new JdbcMessageAccess(db).readVisiblePreview(a,"g","m").isEmpty());
 }
}
