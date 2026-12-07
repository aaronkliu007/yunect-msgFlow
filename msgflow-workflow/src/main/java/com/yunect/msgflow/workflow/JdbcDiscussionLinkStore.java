package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.DiscussionLinks.Source;
import com.yunect.msgflow.workflow.api.DiscussionLinkConflictException;
import com.yunect.msgflow.workflow.api.DiscussionLinks.WorkItem;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;

/** Own-module storage only; the supplied data source must use a workflow-specific account. */
public final class JdbcDiscussionLinkStore {
    private final DataSource dataSource;
    public JdbcDiscussionLinkStore(DataSource dataSource) { this.dataSource=Objects.requireNonNull(dataSource); }
    public Optional<Source> find(ChatIdentity actor,WorkItem item) {
        try(var c=dataSource.getConnection()) {return find(c,actor,item);}
        catch(SQLException failure) {throw new IllegalStateException("Unable to read discussion link",failure);}
    }
    public void put(ChatIdentity actor,WorkItem item,Source source) {
        for(int attempt=0;attempt<2;attempt++) try(var c=dataSource.getConnection()) {
            c.setAutoCommit(false);
            try {
                var previous=find(c,actor,item);
                if(previous.isPresent()) {
                    if(!previous.get().equals(source))throw new DiscussionLinkConflictException();
                    c.commit();return;
                }
                String id=UUID.randomUUID().toString();
                try(var insert=c.prepareStatement("INSERT INTO msgflow_workflow_link (link_id,issuer,tenant_id,project_id,work_item_id,conversation_id) VALUES (?,?,?,?,?,?)")) {
                    insert.setString(1,id);insert.setString(2,actor.issuer());insert.setString(3,actor.tenantId());insert.setString(4,item.projectId());insert.setString(5,item.workItemId().toString());insert.setString(6,source.conversationId());insert.executeUpdate();
                }
                try(var insert=c.prepareStatement("INSERT INTO msgflow_workflow_link_message (link_id,ordinal,message_id) VALUES (?,?,?)")) {
                    for(int i=0;i<source.messageIds().size();i++) {insert.setString(1,id);insert.setInt(2,i);insert.setString(3,source.messageIds().get(i));insert.addBatch();}insert.executeBatch();
                }
                c.commit();return;
            } catch(SQLException failure) {
                c.rollback();if(attempt==0 && (failure.getErrorCode()==1062 || "23505".equals(failure.getSQLState())))continue;
                throw new IllegalStateException("Unable to save discussion link",failure);
            } catch(RuntimeException failure) {c.rollback();throw failure;}
        } catch(SQLException failure) {throw new IllegalStateException("Unable to save discussion link",failure);}
        throw new IllegalStateException("Unable to save discussion link");
    }
    private Optional<Source> find(Connection c,ChatIdentity actor,WorkItem item) throws SQLException {
        try(var query=c.prepareStatement("SELECT link_id,conversation_id FROM msgflow_workflow_link WHERE issuer=? AND tenant_id=? AND project_id=? AND work_item_id=?")) {
            query.setString(1,actor.issuer());query.setString(2,actor.tenantId());query.setString(3,item.projectId());query.setString(4,item.workItemId().toString());
            try(var rows=query.executeQuery()) {
                if(!rows.next())return Optional.empty();String id=rows.getString(1),conversation=rows.getString(2);
                try(var children=c.prepareStatement("SELECT message_id FROM msgflow_workflow_link_message WHERE link_id=? ORDER BY ordinal")) {
                    children.setString(1,id);try(var result=children.executeQuery()) {
                        var messages=new ArrayList<String>();while(result.next())messages.add(result.getString(1));
                        if(messages.isEmpty()||messages.size()>20)throw new IllegalStateException("Invalid persisted discussion link");
                        return Optional.of(new Source(conversation,messages));
                    }
                }
            }
        }
    }
}
