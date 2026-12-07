package com.yunect.msgflow.workflow;

import com.yunect.msgflow.workflow.api.DiscussionCreationConflictException;
import com.yunect.msgflow.workflow.api.DiscussionWorkItems;
import com.yunect.msgflow.workflow.api.SelectionUnavailableException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;

/** Workflow-owned request ledger; contains only identifiers and request hashes. */
final class JdbcCreationStore {
    private final DataSource dataSource;
    JdbcCreationStore(DataSource dataSource){this.dataSource=Objects.requireNonNull(dataSource);}
    record Saved(String hash,String phase,String project,String conversation,List<String> messages) { }
    String reserve(DiscussionWorkItems.Command command,String hash,String owner){
        try(var c=dataSource.getConnection()) {
            c.setAutoCommit(false);
            try {
                try(var insert=c.prepareStatement("INSERT INTO msgflow_workflow_creation(operation_id,request_hash,owner_hash,project_id,conversation_id,phase) VALUES (?,?,?,?,?,?)")) {
                    insert.setString(1,command.operationId().toString());insert.setString(2,hash);insert.setString(3,owner);
                    insert.setString(4,command.projectId());insert.setString(5,command.conversationId());insert.setString(6,"RESERVED");insert.executeUpdate();
                }
                try(var insert=c.prepareStatement("INSERT INTO msgflow_workflow_creation_message(operation_id,ordinal,message_id) VALUES (?,?,?)")){
                    for(int i=0;i<command.messageIds().size();i++){insert.setString(1,command.operationId().toString());insert.setInt(2,i);insert.setString(3,command.messageIds().get(i));insert.addBatch();}insert.executeBatch();
                }
                c.commit();return "RESERVED";
            } catch(SQLException failure){
                c.rollback();if(failure.getErrorCode()!=1062&&!"23505".equals(failure.getSQLState()))throw failure;
                try(var query=c.prepareStatement("SELECT request_hash,phase FROM msgflow_workflow_creation WHERE operation_id=?")) {
                    query.setString(1,command.operationId().toString());try(var rows=query.executeQuery()) {
                        if(!rows.next()||!hash.equals(rows.getString(1)))throw new DiscussionCreationConflictException();
                        String phase=rows.getString(2);if(!Set.of("RESERVED","CREATED","LINKED").contains(phase))throw new IllegalStateException("Invalid creation state");
                        return phase;
                    }
                }
            } catch(RuntimeException failure){c.rollback();throw failure;}
        } catch(SQLException failure){throw new IllegalStateException("Creation state unavailable",failure);}
    }
    Saved findConfirmed(UUID id,String owner){
        try(var c=dataSource.getConnection();var query=c.prepareStatement("SELECT request_hash,phase,project_id,conversation_id FROM msgflow_workflow_creation WHERE operation_id=? AND owner_hash=?")){
            query.setString(1,id.toString());query.setString(2,owner);
            try(var rows=query.executeQuery()){
                if(!rows.next())throw new SelectionUnavailableException();
                String hash=rows.getString(1),phase=rows.getString(2),project=rows.getString(3),conversation=rows.getString(4);
                if(!Set.of("CREATED","LINKED").contains(phase))throw new SelectionUnavailableException();
                var messages=new ArrayList<String>();
                try(var children=c.prepareStatement("SELECT message_id FROM msgflow_workflow_creation_message WHERE operation_id=? ORDER BY ordinal")){
                    children.setString(1,id.toString());try(var items=children.executeQuery()){while(items.next())messages.add(items.getString(1));}
                }
                if(messages.isEmpty()||messages.size()>20)throw new IllegalStateException("Invalid creation state");
                return new Saved(hash,phase,project,conversation,List.copyOf(messages));
            }
        }catch(SQLException failure){throw new IllegalStateException("Creation state unavailable",failure);}
    }
    void advance(UUID id,String hash,String from,String to){
        try(var c=dataSource.getConnection();var update=c.prepareStatement("UPDATE msgflow_workflow_creation SET phase=? WHERE operation_id=? AND request_hash=? AND phase=?")){
            c.setAutoCommit(true);update.setString(1,to);update.setString(2,id.toString());update.setString(3,hash);update.setString(4,from);
            if(update.executeUpdate()==0)try(var query=c.prepareStatement("SELECT phase FROM msgflow_workflow_creation WHERE operation_id=? AND request_hash=?")){
                query.setString(1,id.toString());query.setString(2,hash);try(var rows=query.executeQuery()){
                    if(!rows.next()||!(to.equals(rows.getString(1))||("CREATED".equals(to)&&"LINKED".equals(rows.getString(1)))))throw new IllegalStateException("Creation state unavailable");
                }
            }
        }catch(SQLException failure){throw new IllegalStateException("Creation state unavailable",failure);}
    }
}
