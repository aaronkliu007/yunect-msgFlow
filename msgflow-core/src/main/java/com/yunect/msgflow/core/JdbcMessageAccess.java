package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.MessageAccess;
import com.yunect.msgflow.core.api.MessageHistory;
import com.yunect.msgflow.core.api.MessageContext;
import com.yunect.msgflow.core.api.MessageSearch;
import com.yunect.msgflow.core.api.VisibleMessageSenders;
import com.yunect.msgflow.core.api.MessageReplyReferences;
import com.yunect.msgflow.core.api.JoinedConversations;
import com.yunect.msgflow.core.api.RecentConversations;
import com.yunect.msgflow.core.api.MessageSelectionAccess;
import com.yunect.msgflow.core.api.ChatIdentity;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;
import java.util.List;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Collections;
import javax.sql.DataSource;

/** Reads only messages authorized by the current core membership in the same query. */
public final class JdbcMessageAccess implements MessageAccess, MessageSelectionAccess, MessageHistory, JoinedConversations, RecentConversations, MessageContext, MessageSearch, VisibleMessageSenders, MessageReplyReferences {
    private final DataSource dataSource;
    private final boolean directoryRequired;

    public JdbcMessageAccess(DataSource dataSource) {
        this(dataSource,false);
    }
    public JdbcMessageAccess(DataSource dataSource,boolean directoryRequired) {this.dataSource=Objects.requireNonNull(dataSource,"dataSource");this.directoryRequired=directoryRequired;}

    @Override
    public Optional<String> readVisiblePreview(ChatIdentity actor, String conversationId, String messageId) {
        validate(messageId);
        return readVisiblePreviews(actor, conversationId, List.of(messageId)).map(values -> values.getFirst());
    }

    @Override
    public Optional<List<String>> readVisiblePreviews(ChatIdentity actor, String conversationId, List<String> messageIds) {
        Objects.requireNonNull(actor, "actor"); validate(conversationId);
        if (messageIds == null || messageIds.isEmpty() || messageIds.size() > 20) throw new IllegalArgumentException("Invalid selection");
        messageIds.forEach(JdbcMessageAccess::validate);
        if (new HashSet<>(messageIds).size() != messageIds.size()) throw new IllegalArgumentException("Duplicate selection");
        String sql = "SELECT m.message_id, m.content FROM msgflow_core_message m "
            + "JOIN msgflow_core_membership p ON p.issuer = m.issuer AND p.tenant_id = m.tenant_id AND p.conversation_id = m.conversation_id "
            + "WHERE p.issuer = ? AND p.tenant_id = ? AND p.subject_id = ? AND m.conversation_id = ? AND m.message_id IN ("
            + String.join(",", Collections.nCopies(messageIds.size(), "?")) + ") "
            + "AND p.active = TRUE AND (p.history_visible = TRUE OR m.created_at >= p.joined_at)" + directoryPredicate();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, actor.issuer());
            statement.setString(2, actor.tenantId());
            statement.setString(3, actor.subjectId());
            statement.setString(4, conversationId);
            for (int i = 0; i < messageIds.size(); i++) statement.setString(i + 5, messageIds.get(i));
            try (ResultSet result = statement.executeQuery()) {
                var found = new HashMap<String, String>();
                while (result.next()) found.put(result.getString(1), result.getString(2));
                if (found.size() != messageIds.size()) return Optional.empty();
                return Optional.of(messageIds.stream().map(found::get).toList());
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("Unable to read authorized message", failure);
        }
    }

    @Override
    public List<String> listJoinedConversations(ChatIdentity actor, int limit, String afterConversationId) {
        Objects.requireNonNull(actor, "actor");
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("Invalid page size");
        if (afterConversationId != null) validate(afterConversationId);
        String sql = "SELECT p.conversation_id FROM msgflow_core_membership p WHERE p.issuer=? AND p.tenant_id=? AND p.subject_id=? AND p.active=TRUE "
            + directoryPredicate() + (afterConversationId == null ? "" : " AND p.conversation_id>? ") + " ORDER BY p.conversation_id LIMIT ?";
        try (Connection c=dataSource.getConnection(); PreparedStatement statement=c.prepareStatement(sql)) {
            int i=1; statement.setString(i++,actor.issuer()); statement.setString(i++,actor.tenantId()); statement.setString(i++,actor.subjectId());
            if (afterConversationId != null) statement.setString(i++,afterConversationId);
            statement.setInt(i,limit);
            try (ResultSet rows=statement.executeQuery()) {
                var result=new java.util.ArrayList<String>(); while(rows.next()) result.add(rows.getString(1)); return List.copyOf(result);
            }
        } catch (SQLException failure) { throw new IllegalStateException("Unable to read joined conversations",failure); }
    }

    @Override
    public List<RecentConversations.Entry> listRecentConversations(ChatIdentity actor, int limit, RecentConversations.Cursor after) {
        Objects.requireNonNull(actor, "actor");
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("Invalid page size");
        if (after != null) {
            validate(after.conversationId());
            if (after.activityAt() == null || after.activityAt().isBefore(java.time.Instant.parse("1000-01-01T00:00:00Z")) || !after.activityAt().isBefore(java.time.Instant.parse("+10000-01-01T00:00:00Z")) || after.activityAt().getNano() % 1000 != 0) throw new IllegalArgumentException("Invalid cursor");
        }
        String activity="COALESCE(MAX(m.created_at),p.joined_at)";
        String sql="SELECT p.conversation_id,"+activity+" AS activity_at FROM msgflow_core_membership p LEFT JOIN msgflow_core_message m ON m.issuer=p.issuer AND m.tenant_id=p.tenant_id AND m.conversation_id=p.conversation_id AND (p.history_visible=TRUE OR m.created_at>=p.joined_at) WHERE p.issuer=? AND p.tenant_id=? AND p.subject_id=? AND p.active=TRUE "+directoryPredicate()+" GROUP BY p.conversation_id,p.joined_at "+(after==null?"":" HAVING ("+activity+"<? OR ("+activity+"=? AND p.conversation_id>?)) ")+" ORDER BY activity_at DESC,p.conversation_id ASC LIMIT ?";
        try (Connection c=dataSource.getConnection(); PreparedStatement statement=c.prepareStatement(sql)) {
            int i=1;statement.setString(i++,actor.issuer());statement.setString(i++,actor.tenantId());statement.setString(i++,actor.subjectId());
            if(after!=null){var timestamp=java.sql.Timestamp.from(after.activityAt());statement.setTimestamp(i++,timestamp,utc());statement.setTimestamp(i++,timestamp,utc());statement.setString(i++,after.conversationId());}
            statement.setInt(i,limit);
            try(ResultSet rows=statement.executeQuery()){var result=new java.util.ArrayList<RecentConversations.Entry>();while(rows.next())result.add(new RecentConversations.Entry(rows.getString(1),rows.getTimestamp(2,utc()).toInstant()));return List.copyOf(result);}
        } catch(SQLException failure){throw new IllegalStateException("Unable to read recent conversations",failure);}
    }

    @Override
    public Optional<List<MessageHistory.Entry>> listVisibleMessages(ChatIdentity actor, String conversationId, int limit, MessageHistory.Cursor before) {
        Objects.requireNonNull(actor, "actor"); validate(conversationId);
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("Invalid page size");
        if (before != null) {
            if (before.createdAt() == null || before.createdAt().isBefore(java.time.Instant.parse("1000-01-01T00:00:00Z"))
                    || !before.createdAt().isBefore(java.time.Instant.parse("+10000-01-01T00:00:00Z"))
                    || before.createdAt().getNano() % 1000 != 0) throw new IllegalArgumentException("Invalid cursor");
            validate(before.messageId());
        }
        String cursor = before == null ? "" : " AND (m.created_at < ? OR (m.created_at = ? AND m.message_id < ?))";
        String sql = "SELECT m.message_id,m.sender_subject_id,m.created_at,m.content FROM msgflow_core_membership p "
            + "LEFT JOIN msgflow_core_message m ON m.issuer=p.issuer AND m.tenant_id=p.tenant_id AND m.conversation_id=p.conversation_id "
            + "AND (p.history_visible=TRUE OR m.created_at>=p.joined_at)" + cursor + " "
            + "WHERE p.issuer=? AND p.tenant_id=? AND p.subject_id=? AND p.conversation_id=? AND p.active=TRUE " + directoryPredicate() + " "
            + "ORDER BY m.created_at DESC,m.message_id DESC LIMIT ?";
        try (Connection connection=dataSource.getConnection(); PreparedStatement statement=connection.prepareStatement(sql)) {
            int i=1;
            if (before != null) {
                var timestamp=java.sql.Timestamp.from(before.createdAt());
                statement.setTimestamp(i++,timestamp,utc()); statement.setTimestamp(i++,timestamp,utc()); statement.setString(i++,before.messageId());
            }
            statement.setString(i++,actor.issuer()); statement.setString(i++,actor.tenantId()); statement.setString(i++,actor.subjectId());
            statement.setString(i++,conversationId); statement.setInt(i,limit);
            try (ResultSet rows=statement.executeQuery()) {
                if (!rows.next()) return Optional.empty();
                var entries=new java.util.ArrayList<MessageHistory.Entry>();
                do {
                    String id=rows.getString(1);
                    if (id!=null) entries.add(new MessageHistory.Entry(id,rows.getString(2),rows.getTimestamp(3,utc()).toInstant(),rows.getString(4)));
                } while(rows.next());
                return Optional.of(List.copyOf(entries));
            }
        } catch (SQLException failure) { throw new IllegalStateException("Unable to read authorized history",failure); }
    }
    @Override
    public List<MessageReplyReferences.Reference> visibleReplyReferences(ChatIdentity actor,String conversationId,List<String> messageIds){
        Objects.requireNonNull(actor,"actor");validate(conversationId);if(messageIds==null||messageIds.isEmpty()||messageIds.size()>100||new HashSet<>(messageIds).size()!=messageIds.size())throw new IllegalArgumentException("Invalid messages");messageIds.forEach(JdbcMessageAccess::validate);
        String sql="SELECT r.message_id,o.message_id,o.content,o.sender_subject_id FROM msgflow_core_membership p JOIN msgflow_core_message_reply r ON r.issuer=p.issuer AND r.tenant_id=p.tenant_id AND r.conversation_id=p.conversation_id JOIN msgflow_core_message m ON m.issuer=r.issuer AND m.tenant_id=r.tenant_id AND m.conversation_id=r.conversation_id AND m.message_id=r.message_id LEFT JOIN msgflow_core_message o ON o.issuer=r.issuer AND o.tenant_id=r.tenant_id AND o.conversation_id=r.conversation_id AND o.message_id=r.referenced_message_id AND (p.history_visible=TRUE OR o.created_at>=p.joined_at) WHERE p.issuer=? AND p.tenant_id=? AND p.subject_id=? AND p.conversation_id=? AND p.active=TRUE AND (p.history_visible=TRUE OR m.created_at>=p.joined_at)"+directoryPredicate()+" AND r.message_id IN ("+String.join(",",Collections.nCopies(messageIds.size(),"?"))+")";
        try(Connection c=dataSource.getConnection();PreparedStatement s=c.prepareStatement(sql)){int i=1;s.setString(i++,actor.issuer());s.setString(i++,actor.tenantId());s.setString(i++,actor.subjectId());s.setString(i++,conversationId);for(String id:messageIds)s.setString(i++,id);try(ResultSet r=s.executeQuery()){var out=new java.util.ArrayList<MessageReplyReferences.Reference>();while(r.next())out.add(new MessageReplyReferences.Reference(r.getString(1),r.getString(2),r.getString(3),r.getString(4)));return List.copyOf(out);}}
        catch(SQLException e){throw new IllegalStateException("Unable to read reply references",e);}
    }

    @Override
    public List<VisibleMessageSenders.Sender> visibleSenders(ChatIdentity actor,String conversationId,List<String> subjectIds){
        Objects.requireNonNull(actor,"actor");validate(conversationId);if(subjectIds==null||subjectIds.isEmpty()||subjectIds.size()>100||new HashSet<>(subjectIds).size()!=subjectIds.size())throw new IllegalArgumentException("Invalid sender list");
        for(String id:subjectIds)if(id==null||id.isBlank()||id.length()>255||id.chars().anyMatch(Character::isISOControl))throw new IllegalArgumentException("Invalid sender");
        if(!directoryRequired)return List.of();
        String sql="SELECT DISTINCT m.sender_subject_id,e.display_name,e.enabled FROM msgflow_core_membership p JOIN msgflow_core_message m ON m.issuer=p.issuer AND m.tenant_id=p.tenant_id AND m.conversation_id=p.conversation_id LEFT JOIN msgflow_core_employee e ON e.issuer=m.issuer AND e.tenant_id=m.tenant_id AND e.subject_id=m.sender_subject_id WHERE p.issuer=? AND p.tenant_id=? AND p.subject_id=? AND p.conversation_id=? AND p.active=TRUE AND (p.history_visible=TRUE OR m.created_at>=p.joined_at)"+directoryPredicate()+" AND m.sender_subject_id IN ("+String.join(",",Collections.nCopies(subjectIds.size(),"?"))+")";
        try(Connection c=dataSource.getConnection();PreparedStatement s=c.prepareStatement(sql)){int i=1;s.setString(i++,actor.issuer());s.setString(i++,actor.tenantId());s.setString(i++,actor.subjectId());s.setString(i++,conversationId);for(var id:subjectIds)s.setString(i++,id);try(var r=s.executeQuery()){var result=new java.util.ArrayList<VisibleMessageSenders.Sender>();while(r.next()){String id=r.getString(1),name=r.getString(2);boolean active=r.getBoolean(3);Boolean enabled=r.wasNull()?null:active;result.add(new VisibleMessageSenders.Sender(id,name==null?id:name,enabled));}return List.copyOf(result);}}
        catch(SQLException e){throw new IllegalStateException("Unable to read visible senders",e);}
    }

    @Override
    public List<MessageSearch.Entry> searchVisibleMessages(ChatIdentity actor,String keyword,int limit,MessageSearch.Cursor after){
        Objects.requireNonNull(actor,"actor");if(keyword==null||keyword.isBlank()||keyword.length()>128||keyword.chars().anyMatch(Character::isISOControl)||limit<1||limit>50)throw new IllegalArgumentException("Invalid search");
        if(after!=null){validate(after.conversationId());validate(after.messageId());if(after.createdAt()==null||after.createdAt().isBefore(java.time.Instant.parse("1000-01-01T00:00:00Z"))||!after.createdAt().isBefore(java.time.Instant.parse("+10000-01-01T00:00:00Z"))||after.createdAt().getNano()%1000!=0)throw new IllegalArgumentException("Invalid cursor");}
        String cursor=after==null?"":" AND (m.created_at<? OR (m.created_at=? AND (m.conversation_id>? OR (m.conversation_id=? AND m.message_id>?))))";
        String sql="SELECT m.conversation_id,m.message_id,m.sender_subject_id,m.created_at,m.content FROM msgflow_core_membership p JOIN msgflow_core_message m ON m.issuer=p.issuer AND m.tenant_id=p.tenant_id AND m.conversation_id=p.conversation_id WHERE p.issuer=? AND p.tenant_id=? AND p.subject_id=? AND p.active=TRUE AND (p.history_visible=TRUE OR m.created_at>=p.joined_at)"+directoryPredicate()+" AND m.content LIKE ? ESCAPE '!'"+cursor+" ORDER BY m.created_at DESC,m.conversation_id ASC,m.message_id ASC LIMIT ?";
        try(Connection c=dataSource.getConnection();PreparedStatement s=c.prepareStatement(sql)){int i=1;s.setString(i++,actor.issuer());s.setString(i++,actor.tenantId());s.setString(i++,actor.subjectId());s.setString(i++,"%"+keyword.trim().replace("!","!!").replace("%","!%").replace("_","!_")+"%");if(after!=null){var time=java.sql.Timestamp.from(after.createdAt());s.setTimestamp(i++,time,utc());s.setTimestamp(i++,time,utc());s.setString(i++,after.conversationId());s.setString(i++,after.conversationId());s.setString(i++,after.messageId());}s.setInt(i,limit);try(var r=s.executeQuery()){var entries=new java.util.ArrayList<MessageSearch.Entry>();while(r.next())entries.add(new MessageSearch.Entry(r.getString(1),r.getString(2),r.getString(3),r.getTimestamp(4,utc()).toInstant(),r.getString(5)));return List.copyOf(entries);}}
        catch(SQLException e){throw new IllegalStateException("Unable to search messages",e);}
    }

    @Override
    public Optional<List<MessageHistory.Entry>> visibleMessageDetails(ChatIdentity actor,String conversationId,List<String> messageIds){
        Objects.requireNonNull(actor,"actor");validate(conversationId);if(messageIds==null||messageIds.isEmpty()||messageIds.size()>20||new HashSet<>(messageIds).size()!=messageIds.size())throw new IllegalArgumentException("Invalid selection");messageIds.forEach(JdbcMessageAccess::validate);
        String sql="SELECT m.message_id,m.sender_subject_id,m.created_at,m.content FROM msgflow_core_membership p JOIN msgflow_core_message m ON m.issuer=p.issuer AND m.tenant_id=p.tenant_id AND m.conversation_id=p.conversation_id WHERE p.issuer=? AND p.tenant_id=? AND p.subject_id=? AND p.conversation_id=? AND p.active=TRUE AND (p.history_visible=TRUE OR m.created_at>=p.joined_at)"+directoryPredicate()+" AND m.message_id IN ("+String.join(",",Collections.nCopies(messageIds.size(),"?"))+")";
        try(Connection c=dataSource.getConnection();PreparedStatement s=c.prepareStatement(sql)){int i=1;s.setString(i++,actor.issuer());s.setString(i++,actor.tenantId());s.setString(i++,actor.subjectId());s.setString(i++,conversationId);for(String id:messageIds)s.setString(i++,id);try(ResultSet r=s.executeQuery()){var found=new HashMap<String,MessageHistory.Entry>();while(r.next()){String id=r.getString(1);found.put(id,new MessageHistory.Entry(id,r.getString(2),r.getTimestamp(3,utc()).toInstant(),r.getString(4)));}return found.size()==messageIds.size()?Optional.of(messageIds.stream().map(found::get).toList()):Optional.empty();}}
        catch(SQLException e){throw new IllegalStateException("Unable to read message details",e);}
    }

    @Override
    public Optional<MessageContext.Window> aroundVisibleMessage(ChatIdentity actor,String conversationId,String messageId,int eachSide) {
        Objects.requireNonNull(actor,"actor");validate(conversationId);validate(messageId);
        if(eachSide<1||eachSide>50)throw new IllegalArgumentException("Invalid context size");
        try(Connection c=dataSource.getConnection()){
            String anchorSql="SELECT a.created_at FROM msgflow_core_membership p JOIN msgflow_core_message a ON a.issuer=p.issuer AND a.tenant_id=p.tenant_id AND a.conversation_id=p.conversation_id WHERE p.issuer=? AND p.tenant_id=? AND p.subject_id=? AND p.conversation_id=? AND p.active=TRUE AND a.message_id=? AND (p.history_visible=TRUE OR a.created_at>=p.joined_at)"+directoryPredicate();
            java.time.Instant at;try(var s=c.prepareStatement(anchorSql)){s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,actor.subjectId());s.setString(4,conversationId);s.setString(5,messageId);try(var r=s.executeQuery()){if(!r.next())return Optional.empty();at=r.getTimestamp(1,utc()).toInstant();}}
            var newer=relativeMessages(c,actor,conversationId,at,messageId,true,eachSide+1);
            var older=relativeMessages(c,actor,conversationId,at,messageId,false,eachSide+2);
            if(older.stream().noneMatch(e->e.messageId().equals(messageId)))return Optional.empty();
            boolean hasNewer=newer.size()>eachSide,hasOlder=older.size()>eachSide+1;
            if(hasNewer)newer.removeLast();if(hasOlder)older.removeLast();java.util.Collections.reverse(newer);newer.addAll(older);
            return Optional.of(new MessageContext.Window(List.copyOf(newer),hasOlder,hasNewer));
        }catch(SQLException e){throw new IllegalStateException("Unable to read message context",e);}
    }
    private java.util.ArrayList<MessageHistory.Entry> relativeMessages(Connection c,ChatIdentity actor,String conversation,java.time.Instant at,String id,boolean newer,int limit)throws SQLException{
        String cmp=newer?">":"<";String order=newer?"ASC":"DESC";
        String sql="SELECT m.message_id,m.sender_subject_id,m.created_at,m.content FROM msgflow_core_membership p JOIN msgflow_core_message m ON m.issuer=p.issuer AND m.tenant_id=p.tenant_id AND m.conversation_id=p.conversation_id WHERE p.issuer=? AND p.tenant_id=? AND p.subject_id=? AND p.conversation_id=? AND p.active=TRUE AND (p.history_visible=TRUE OR m.created_at>=p.joined_at)"+directoryPredicate()+" AND (m.created_at "+cmp+" ? OR (m.created_at=? AND m.message_id "+cmp+(newer?" ?":"= ?")+")) ORDER BY m.created_at "+order+",m.message_id "+order+" LIMIT ?";
        try(var s=c.prepareStatement(sql)){int i=1;s.setString(i++,actor.issuer());s.setString(i++,actor.tenantId());s.setString(i++,actor.subjectId());s.setString(i++,conversation);s.setTimestamp(i++,java.sql.Timestamp.from(at),utc());s.setTimestamp(i++,java.sql.Timestamp.from(at),utc());s.setString(i++,id);s.setInt(i,limit);try(var r=s.executeQuery()){var out=new java.util.ArrayList<MessageHistory.Entry>();while(r.next())out.add(new MessageHistory.Entry(r.getString(1),r.getString(2),r.getTimestamp(3,utc()).toInstant(),r.getString(4)));return out;}}
    }
    @Override
    public Optional<List<MessageHistory.Entry>> listVisibleMessagesAfter(ChatIdentity actor,String conversation,int limit,MessageHistory.Cursor after){
        Objects.requireNonNull(actor,"actor");validate(conversation);if(limit<1||limit>100||after==null||after.createdAt()==null||after.createdAt().isBefore(java.time.Instant.parse("1000-01-01T00:00:00Z"))||!after.createdAt().isBefore(java.time.Instant.parse("+10000-01-01T00:00:00Z"))||after.createdAt().getNano()%1000!=0)throw new IllegalArgumentException("Invalid cursor");validate(after.messageId());
        try(Connection c=dataSource.getConnection()){
            String sql="SELECT 1 FROM msgflow_core_membership p WHERE p.issuer=? AND p.tenant_id=? AND p.subject_id=? AND p.conversation_id=? AND p.active=TRUE"+directoryPredicate();try(var s=c.prepareStatement(sql)){s.setString(1,actor.issuer());s.setString(2,actor.tenantId());s.setString(3,actor.subjectId());s.setString(4,conversation);try(var r=s.executeQuery()){if(!r.next())return Optional.empty();}}
            var entries=relativeMessages(c,actor,conversation,after.createdAt(),after.messageId(),true,limit);java.util.Collections.reverse(entries);return Optional.of(List.copyOf(entries));
        }catch(SQLException e){throw new IllegalStateException("Unable to read newer messages",e);}
    }
    private static java.util.Calendar utc() { return java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")); }
    private String directoryPredicate(){return directoryRequired?" AND EXISTS (SELECT 1 FROM msgflow_core_employee e WHERE e.issuer=p.issuer AND e.tenant_id=p.tenant_id AND e.subject_id=p.subject_id AND e.enabled=TRUE)":"";}

    private static void validate(String id) {
        if (id == null || id.isBlank() || id.length() > 128 || id.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid identifier");
        }
    }
}
