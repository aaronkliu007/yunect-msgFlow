package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.MessageReadState;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import javax.sql.DataSource;

/** Persists read positions in core storage and checks current membership in every operation. */
public final class JdbcMessageReadState implements MessageReadState {
 private final DataSource source; private final boolean directoryRequired;
 public JdbcMessageReadState(DataSource source,boolean directoryRequired){this.source=Objects.requireNonNull(source);this.directoryRequired=directoryRequired;}
 private static Calendar utc(){return Calendar.getInstance(TimeZone.getTimeZone("UTC"));}
 private static void validate(String id){if(id==null||id.isBlank()||id.length()>128||id.chars().anyMatch(Character::isISOControl))throw new IllegalArgumentException("Invalid identifier");}
 private static int key(PreparedStatement s,int i,ChatIdentity a,String conversation)throws SQLException{s.setString(i++,a.issuer());s.setString(i++,a.tenantId());s.setString(i++,conversation);s.setString(i++,a.subjectId());return i;}
 @Override public OptionalLong unreadCount(ChatIdentity actor,String conversation){var values=unreadCounts(actor,List.of(conversation));return values.containsKey(conversation)?OptionalLong.of(values.get(conversation)):OptionalLong.empty();}
 @Override public List<UnreadConversation> unreadConversations(ChatIdentity actor,int limit,Instant before,String afterConversation){
  Objects.requireNonNull(actor);if(limit<1||limit>100||(before==null)!=(afterConversation==null))throw new IllegalArgumentException("Invalid page");if(afterConversation!=null)validate(afterConversation);
  String directory=directoryRequired?" AND EXISTS (SELECT 1 FROM msgflow_core_employee e WHERE e.issuer=p.issuer AND e.tenant_id=p.tenant_id AND e.subject_id=p.subject_id AND e.enabled=TRUE)":"";
  String cursor=before==null?"":" HAVING MAX(m.created_at)<? OR (MAX(m.created_at)=? AND p.conversation_id>?)";
  String sql="SELECT p.conversation_id,COUNT(m.message_id),MAX(m.created_at) FROM msgflow_core_membership p LEFT JOIN msgflow_core_read_state r ON r.issuer=p.issuer AND r.tenant_id=p.tenant_id AND r.conversation_id=p.conversation_id AND r.subject_id=p.subject_id AND r.membership_joined_at=p.joined_at JOIN msgflow_core_message m ON m.issuer=p.issuer AND m.tenant_id=p.tenant_id AND m.conversation_id=p.conversation_id AND m.sender_subject_id<>p.subject_id AND (p.history_visible=TRUE OR m.created_at>=p.joined_at) AND (r.message_id IS NULL OR m.created_at>r.message_at OR (m.created_at=r.message_at AND m.message_id>r.message_id)) WHERE p.issuer=? AND p.tenant_id=? AND p.subject_id=? AND p.active=TRUE"+directory+" GROUP BY p.conversation_id"+cursor+" ORDER BY MAX(m.created_at) DESC,p.conversation_id ASC LIMIT ?";
  try(var c=source.getConnection();var s=c.prepareStatement(sql)){int i=1;s.setString(i++,actor.issuer());s.setString(i++,actor.tenantId());s.setString(i++,actor.subjectId());if(before!=null){s.setTimestamp(i++,Timestamp.from(before),utc());s.setTimestamp(i++,Timestamp.from(before),utc());s.setString(i++,afterConversation);}s.setInt(i,limit);try(var rows=s.executeQuery()){var result=new ArrayList<UnreadConversation>();while(rows.next())result.add(new UnreadConversation(rows.getString(1),rows.getLong(2),rows.getTimestamp(3,utc()).toInstant()));return List.copyOf(result);}}catch(SQLException e){throw new IllegalStateException("Unable to list unread conversations",e);}
 }
 @Override public Map<String,Long> unreadCounts(ChatIdentity actor,List<String> conversations){
  Objects.requireNonNull(actor);if(conversations==null||conversations.isEmpty()||conversations.size()>100)throw new IllegalArgumentException("Invalid conversations");conversations.forEach(JdbcMessageReadState::validate);if(new HashSet<>(conversations).size()!=conversations.size())throw new IllegalArgumentException("Duplicate conversations");
  String directory=directoryRequired?" AND EXISTS (SELECT 1 FROM msgflow_core_employee e WHERE e.issuer=p.issuer AND e.tenant_id=p.tenant_id AND e.subject_id=p.subject_id AND e.enabled=TRUE)":"";
  String sql="SELECT p.conversation_id,COUNT(m.message_id) FROM msgflow_core_membership p LEFT JOIN msgflow_core_read_state r ON r.issuer=p.issuer AND r.tenant_id=p.tenant_id AND r.conversation_id=p.conversation_id AND r.subject_id=p.subject_id AND r.membership_joined_at=p.joined_at LEFT JOIN msgflow_core_message m ON m.issuer=p.issuer AND m.tenant_id=p.tenant_id AND m.conversation_id=p.conversation_id AND m.sender_subject_id<>p.subject_id AND (p.history_visible=TRUE OR m.created_at>=p.joined_at) AND (r.message_id IS NULL OR m.created_at>r.message_at OR (m.created_at=r.message_at AND m.message_id>r.message_id)) WHERE p.issuer=? AND p.tenant_id=? AND p.subject_id=? AND p.conversation_id IN ("+String.join(",",Collections.nCopies(conversations.size(),"?"))+") AND p.active=TRUE"+directory+" GROUP BY p.conversation_id";
  try(var c=source.getConnection();var s=c.prepareStatement(sql)){int i=1;s.setString(i++,actor.issuer());s.setString(i++,actor.tenantId());s.setString(i++,actor.subjectId());for(var id:conversations)s.setString(i++,id);try(var rows=s.executeQuery()){var result=new HashMap<String,Long>();while(rows.next())result.put(rows.getString(1),rows.getLong(2));return Map.copyOf(result);}}catch(SQLException e){throw new IllegalStateException("Unable to read unread counts",e);}
 }
 @Override public boolean markRead(ChatIdentity actor,String conversation,String message){
  Objects.requireNonNull(actor);validate(conversation);validate(message);
  try(var c=source.getConnection()) {c.setAutoCommit(false);try{
   if(directoryRequired&&!EmployeeDirectoryLock.active(c,actor,actor.subjectId())){c.rollback();return false;}
   Timestamp joined; boolean history;
   try(var s=c.prepareStatement("SELECT joined_at,history_visible FROM msgflow_core_membership WHERE issuer=? AND tenant_id=? AND conversation_id=? AND subject_id=? AND active=TRUE FOR UPDATE")){key(s,1,actor,conversation);try(var r=s.executeQuery()){if(!r.next()){c.rollback();return false;}joined=r.getTimestamp(1,utc());history=r.getBoolean(2);}}
   Timestamp at;try(var s=c.prepareStatement("SELECT created_at FROM msgflow_core_message WHERE issuer=? AND tenant_id=? AND conversation_id=? AND message_id=?")){s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,conversation);s.setString(4,message);try(var r=s.executeQuery()){if(!r.next()){c.rollback();return false;}at=r.getTimestamp(1,utc());}}
   if(!history&&at.before(joined)){c.rollback();return false;}
   try(var s=c.prepareStatement("DELETE FROM msgflow_core_read_state WHERE issuer=? AND tenant_id=? AND conversation_id=? AND subject_id=? AND membership_joined_at<>?")){int i=key(s,1,actor,conversation);s.setTimestamp(i,joined,utc());s.executeUpdate();}
   try(var s=c.prepareStatement("UPDATE msgflow_core_read_state SET message_at=?,message_id=? WHERE issuer=? AND tenant_id=? AND conversation_id=? AND subject_id=? AND (message_at<? OR (message_at=? AND message_id<?))")){s.setTimestamp(1,at,utc());s.setString(2,message);int i=key(s,3,actor,conversation);s.setTimestamp(i++,at,utc());s.setTimestamp(i++,at,utc());s.setString(i,message);s.executeUpdate();}
   boolean exists;try(var s=c.prepareStatement("SELECT 1 FROM msgflow_core_read_state WHERE issuer=? AND tenant_id=? AND conversation_id=? AND subject_id=?")){key(s,1,actor,conversation);try(var r=s.executeQuery()){exists=r.next();}}
   if(!exists)try(var s=c.prepareStatement("INSERT INTO msgflow_core_read_state (issuer,tenant_id,conversation_id,subject_id,membership_joined_at,message_at,message_id) VALUES (?,?,?,?,?,?,?)")){int i=key(s,1,actor,conversation);s.setTimestamp(i++,joined,utc());s.setTimestamp(i++,at,utc());s.setString(i,message);s.executeUpdate();}
   c.commit();return true;
  }catch(SQLException|RuntimeException e){c.rollback();throw e;}}catch(SQLException e){throw new IllegalStateException("Unable to record reading position",e);}
 }
}
