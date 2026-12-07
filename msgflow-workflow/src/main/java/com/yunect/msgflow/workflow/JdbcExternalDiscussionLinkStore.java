package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.DiscussionLinkConflictException;
import com.yunect.msgflow.workflow.api.DiscussionLinks.Source;
import com.yunect.msgflow.workflow.api.ExternalDiscussionLinks.WorkItem;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;

/** 仅访问工作协作模块自身的存储；不查询其他模块或产品的表。 */
public final class JdbcExternalDiscussionLinkStore {
    private final DataSource dataSource;
    public JdbcExternalDiscussionLinkStore(DataSource dataSource){this.dataSource=Objects.requireNonNull(dataSource);}
    public Optional<Source> find(ChatIdentity actor,WorkItem item){try(var c=dataSource.getConnection()){return find(c,actor,item);}catch(SQLException failure){throw new IllegalStateException("Discussion link unavailable",failure);}}
    public void put(ChatIdentity actor,WorkItem item,Source source){
        for(int attempt=0;attempt<2;attempt++)try(var c=dataSource.getConnection()) {
            c.setAutoCommit(false);
            try {
                var prior=find(c,actor,item);if(prior.isPresent()){if(!prior.get().equals(source))throw new DiscussionLinkConflictException();c.commit();return;}
                String id=UUID.randomUUID().toString();
                try(var s=c.prepareStatement("INSERT INTO msgflow_workflow_external_link (link_id,scope_key,issuer,tenant_id,product_origin,product_tenant_id,project_id,work_item_id,conversation_id) VALUES (?,?,?,?,?,?,?,?,?)")) {
                    s.setString(1,id);s.setString(2,key(actor,item));s.setString(3,actor.issuer());s.setString(4,actor.tenantId());s.setString(5,item.productOrigin());s.setString(6,item.tenantId());s.setString(7,item.projectId());s.setString(8,item.workItemId().toString());s.setString(9,source.conversationId());s.executeUpdate();
                }
                try(var s=c.prepareStatement("INSERT INTO msgflow_workflow_external_link_message (link_id,ordinal,message_id) VALUES (?,?,?)")){for(int i=0;i<source.messageIds().size();i++){s.setString(1,id);s.setInt(2,i);s.setString(3,source.messageIds().get(i));s.addBatch();}s.executeBatch();}
                c.commit();return;
            }catch(SQLException failure){c.rollback();if(attempt==0&&(failure.getErrorCode()==1062||"23505".equals(failure.getSQLState())))continue;throw new IllegalStateException("Discussion link unavailable",failure);}
            catch(RuntimeException failure){c.rollback();throw failure;}
        }catch(SQLException failure){throw new IllegalStateException("Discussion link unavailable",failure);}
        throw new IllegalStateException("Discussion link unavailable");
    }
    private Optional<Source> find(Connection c,ChatIdentity actor,WorkItem item)throws SQLException {
        try(var s=c.prepareStatement("SELECT link_id,issuer,tenant_id,product_origin,product_tenant_id,project_id,work_item_id,conversation_id FROM msgflow_workflow_external_link WHERE scope_key=?")) {
            s.setString(1,key(actor,item));try(var rows=s.executeQuery()) {
                if(!rows.next())return Optional.empty();
                if(!actor.issuer().equals(rows.getString(2))||!actor.tenantId().equals(rows.getString(3))||!item.productOrigin().equals(rows.getString(4))||!item.tenantId().equals(rows.getString(5))||!item.projectId().equals(rows.getString(6))||!item.workItemId().toString().equals(rows.getString(7)))throw new IllegalStateException("Discussion scope mismatch");
                String id=rows.getString(1),conversation=rows.getString(8);var messages=new ArrayList<String>();
                try(var children=c.prepareStatement("SELECT message_id FROM msgflow_workflow_external_link_message WHERE link_id=? ORDER BY ordinal")){children.setString(1,id);try(var result=children.executeQuery()){while(result.next())messages.add(result.getString(1));}}
                if(messages.isEmpty()||messages.size()>20)throw new IllegalStateException("Invalid discussion link");return Optional.of(new Source(conversation,messages));
            }
        }
    }
    private static String key(ChatIdentity actor,WorkItem item) {
        try{var digest=MessageDigest.getInstance("SHA-256");for(String value:new String[]{"msgflow-external-link-v1",actor.issuer(),actor.tenantId(),item.productOrigin(),item.tenantId(),item.projectId(),item.workItemId().toString()}){byte[] bytes=value.getBytes(StandardCharsets.UTF_8);digest.update(ByteBuffer.allocate(4).putInt(bytes.length).array());digest.update(bytes);}return HexFormat.of().formatHex(digest.digest());}
        catch(java.security.NoSuchAlgorithmException unavailable){throw new IllegalStateException(unavailable);}
    }
}
