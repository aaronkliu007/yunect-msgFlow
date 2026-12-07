package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.DiscussionLinks.Source;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TimeZone;
import java.util.UUID;
import javax.sql.DataSource;

/** 工作协作模块只持久化授权范围和凭据摘要。 */
public final class JdbcOpenDiscussionGrantStore {
    private final DataSource source;
    public JdbcOpenDiscussionGrantStore(DataSource source){this.source=Objects.requireNonNull(source);}
    record Grant(UUID id,ChatIdentity owner,String clientId,Source discussion,String tokenHash,String editableText,Instant expiresAt) {
        @Override public String toString(){return "Grant[redacted]";}
    }
    boolean insert(Grant grant) {
        try(var c=source.getConnection()) {c.setAutoCommit(false);
            try {
                try(var s=c.prepareStatement("INSERT INTO msgflow_workflow_discussion_grant (grant_id,issuer,tenant_id,subject_id,client_id,conversation_id,token_hash,edited_text,expires_at) VALUES (?,?,?,?,?,?,?,?,?)")){
                    s.setString(1,grant.id().toString());s.setString(2,grant.owner().issuer());s.setString(3,grant.owner().tenantId());s.setString(4,grant.owner().subjectId());s.setString(5,grant.clientId());s.setString(6,grant.discussion().conversationId());s.setString(7,grant.tokenHash());s.setString(8,grant.editableText());s.setTimestamp(9,Timestamp.from(grant.expiresAt()),utc());s.executeUpdate();
                }
                try(var s=c.prepareStatement("INSERT INTO msgflow_workflow_discussion_grant_message (grant_id,ordinal,message_id) VALUES (?,?,?)")) {for(int i=0;i<grant.discussion().messageIds().size();i++){s.setString(1,grant.id().toString());s.setInt(2,i);s.setString(3,grant.discussion().messageIds().get(i));s.addBatch();}s.executeBatch();}
                c.commit();return true;
            }catch(SQLException failure){c.rollback();if(failure.getErrorCode()==1062||"23505".equals(failure.getSQLState()))return false;throw failure;}
            catch(RuntimeException failure){c.rollback();throw failure;}
        }catch(SQLException failure){throw new IllegalStateException("Discussion grant unavailable",failure);}
    }
    Optional<Grant> find(UUID id) {
        try(var c=source.getConnection();var s=c.prepareStatement("SELECT issuer,tenant_id,subject_id,client_id,conversation_id,token_hash,edited_text,expires_at FROM msgflow_workflow_discussion_grant WHERE grant_id=?")) {
            s.setString(1,id.toString());try(var rows=s.executeQuery()) {if(!rows.next())return Optional.empty();
                var owner=new ChatIdentity(rows.getString(1),rows.getString(2),rows.getString(3));String client=rows.getString(4),conversation=rows.getString(5),hash=rows.getString(6),editableText=rows.getString(7);Instant expires=rows.getTimestamp(8,utc()).toInstant();
                var messages=new ArrayList<String>();try(var q=c.prepareStatement("SELECT message_id FROM msgflow_workflow_discussion_grant_message WHERE grant_id=? ORDER BY ordinal")){q.setString(1,id.toString());try(var r=q.executeQuery()){while(r.next())messages.add(r.getString(1));}}
                if(messages.isEmpty()||messages.size()>20)throw new IllegalStateException("Invalid discussion grant");return Optional.of(new Grant(id,owner,client,new Source(conversation,messages),hash,editableText,expires));
            }
        }catch(SQLException failure){throw new IllegalStateException("Discussion grant unavailable",failure);}
    }
    private static Calendar utc(){return Calendar.getInstance(TimeZone.getTimeZone("UTC"));}
}
