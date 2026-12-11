package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.MessageMentions;
import java.sql.Timestamp;
import java.util.*;
import javax.sql.DataSource;

/** 提及属于聊天核心数据；每次读取均按当前成员身份和可见历史过滤。 */
public final class JdbcMessageMentions implements MessageMentions {
 private final DataSource source;private final boolean directoryRequired;
 public JdbcMessageMentions(DataSource source,boolean directoryRequired){this.source=Objects.requireNonNull(source);this.directoryRequired=directoryRequired;}
 private static Calendar utc(){return Calendar.getInstance(TimeZone.getTimeZone("UTC"));}
 private static void validate(String s){if(s==null||s.isBlank()||s.length()>128||s.chars().anyMatch(Character::isISOControl))throw new IllegalArgumentException("Invalid cursor");}
 @Override public long unreadCount(ChatIdentity actor){
  Objects.requireNonNull(actor);String directory=directoryRequired?" AND EXISTS (SELECT 1 FROM msgflow_core_employee e WHERE e.issuer=p.issuer AND e.tenant_id=p.tenant_id AND e.subject_id=p.subject_id AND e.enabled=TRUE)":"";
  String sql="SELECT COUNT(*) FROM msgflow_core_message_mention n JOIN msgflow_core_membership p ON p.issuer=n.issuer AND p.tenant_id=n.tenant_id AND p.conversation_id=n.conversation_id AND p.subject_id=n.recipient_subject AND p.active=TRUE JOIN msgflow_core_message m ON m.issuer=n.issuer AND m.tenant_id=n.tenant_id AND m.conversation_id=n.conversation_id AND m.message_id=n.message_id LEFT JOIN msgflow_core_read_state r ON r.issuer=p.issuer AND r.tenant_id=p.tenant_id AND r.conversation_id=p.conversation_id AND r.subject_id=p.subject_id AND r.membership_joined_at=p.joined_at WHERE n.issuer=? AND n.tenant_id=? AND n.recipient_hash=? AND n.recipient_subject=? AND (p.history_visible=TRUE OR m.created_at>=p.joined_at) AND (r.message_id IS NULL OR m.created_at>r.message_at OR (m.created_at=r.message_at AND m.message_id>r.message_id))"+directory;
  try(var c=source.getConnection();var s=c.prepareStatement(sql)){s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,JdbcMessageWriter.recipientHash(actor.subjectId()));s.setString(4,actor.subjectId());try(var r=s.executeQuery()){if(!r.next())throw new java.sql.SQLException("Missing count");return r.getLong(1);}}catch(java.sql.SQLException e){throw new IllegalStateException("Unable to count mentions",e);}
 }
 @Override public List<Entry> list(ChatIdentity actor,int limit,Cursor before){
  Objects.requireNonNull(actor);if(limit<1||limit>100)throw new IllegalArgumentException("Invalid limit");if(before!=null){Objects.requireNonNull(before.createdAt());validate(before.conversationId());validate(before.messageId());}
  String directory=directoryRequired?" AND EXISTS (SELECT 1 FROM msgflow_core_employee e WHERE e.issuer=p.issuer AND e.tenant_id=p.tenant_id AND e.subject_id=p.subject_id AND e.enabled=TRUE)":"";
  String cursor=before==null?"":" AND (m.created_at<? OR (m.created_at=? AND (m.conversation_id>? OR (m.conversation_id=? AND m.message_id>?))))";
  String sql="SELECT m.conversation_id,m.message_id,m.created_at,m.sender_subject_id,m.content,CASE WHEN r.message_id IS NOT NULL AND (m.created_at<r.message_at OR (m.created_at=r.message_at AND m.message_id<=r.message_id)) THEN TRUE ELSE FALSE END FROM msgflow_core_message_mention n JOIN msgflow_core_membership p ON p.issuer=n.issuer AND p.tenant_id=n.tenant_id AND p.conversation_id=n.conversation_id AND p.subject_id=n.recipient_subject AND p.active=TRUE JOIN msgflow_core_message m ON m.issuer=n.issuer AND m.tenant_id=n.tenant_id AND m.conversation_id=n.conversation_id AND m.message_id=n.message_id LEFT JOIN msgflow_core_read_state r ON r.issuer=p.issuer AND r.tenant_id=p.tenant_id AND r.conversation_id=p.conversation_id AND r.subject_id=p.subject_id AND r.membership_joined_at=p.joined_at WHERE n.issuer=? AND n.tenant_id=? AND n.recipient_hash=? AND n.recipient_subject=? AND (p.history_visible=TRUE OR m.created_at>=p.joined_at)"+directory+cursor+" ORDER BY m.created_at DESC,m.conversation_id ASC,m.message_id ASC LIMIT ?";
  try(var c=source.getConnection();var s=c.prepareStatement(sql)){int i=1;s.setString(i++,actor.issuer());s.setString(i++,actor.tenantId());s.setString(i++,JdbcMessageWriter.recipientHash(actor.subjectId()));s.setString(i++,actor.subjectId());if(before!=null){s.setTimestamp(i++,Timestamp.from(before.createdAt()),utc());s.setTimestamp(i++,Timestamp.from(before.createdAt()),utc());s.setString(i++,before.conversationId());s.setString(i++,before.conversationId());s.setString(i++,before.messageId());}s.setInt(i,limit);try(var r=s.executeQuery()){var result=new ArrayList<Entry>();while(r.next())result.add(new Entry(r.getString(1),r.getString(2),r.getTimestamp(3,utc()).toInstant(),r.getString(4),r.getString(5),r.getBoolean(6)));return List.copyOf(result);}}catch(java.sql.SQLException e){throw new IllegalStateException("Unable to list mentions",e);}
 }
}
