package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.MessageRefreshQueue;
import java.sql.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import javax.sql.DataSource;

/** 核心自有数据源内领取提醒；不会返回正文或允许外部模块查询私表。 */
public final class JdbcMessageRefreshQueue implements MessageRefreshQueue {
    private final DataSource dataSource;private final Clock clock;private final boolean directoryRequired,groupEnabled;
    public JdbcMessageRefreshQueue(DataSource dataSource,Clock clock,boolean directoryRequired){this(dataSource,clock,directoryRequired,false);}
    public JdbcMessageRefreshQueue(DataSource dataSource,Clock clock,boolean directoryRequired,boolean groupEnabled){this.dataSource=Objects.requireNonNull(dataSource);this.clock=Objects.requireNonNull(clock);this.directoryRequired=directoryRequired;this.groupEnabled=groupEnabled;}
    @Override public Optional<Claim> claim(){
        var now=now();
        try(var c=dataSource.getConnection()){
            c.setAutoCommit(false);
            try {
                String id=null;
                try(var s=c.prepareStatement("SELECT o.event_id FROM msgflow_core_refresh_outbox o WHERE o.available_at<=? AND (o.lease_until IS NULL OR o.lease_until<=?) AND (EXISTS (SELECT 1 FROM msgflow_core_direct d WHERE d.issuer=o.issuer AND d.tenant_id=o.tenant_id AND d.conversation_id=o.conversation_id) "+(groupEnabled?"OR EXISTS (SELECT 1 FROM msgflow_core_group g WHERE g.issuer=o.issuer AND g.tenant_id=o.tenant_id AND g.conversation_id=o.conversation_id)":"")+") ORDER BY o.available_at,o.event_id LIMIT 1 FOR UPDATE")){
                    stamp(s,1,now);stamp(s,2,now);try(var rows=s.executeQuery()){if(rows.next())id=rows.getString(1);}
                }
                if(id==null){c.commit();return Optional.empty();}
                var token=UUID.randomUUID().toString();
                try(var s=c.prepareStatement("UPDATE msgflow_core_refresh_outbox SET lease_token=?,lease_until=?,attempt_count=attempt_count+1 WHERE event_id=?")){
                    s.setString(1,token);stamp(s,2,now.plusSeconds(30));s.setString(3,id);if(s.executeUpdate()!=1)throw new SQLException("Invalid refresh claim");
                }
                c.commit();return Optional.of(new Claim(id,token));
            }catch(SQLException|RuntimeException failure){c.rollback();throw failure;}
        }catch(SQLException failure){throw new IllegalStateException("Refresh queue unavailable",failure);}
    }
    @Override public Optional<List<ChatIdentity>> recipients(Claim claim){
        validate(claim);var now=now();
        String sql="SELECT o.issuer,o.tenant_id,m.subject_id FROM msgflow_core_refresh_outbox o "
            +"JOIN msgflow_core_membership m ON m.issuer=o.issuer AND m.tenant_id=o.tenant_id AND m.conversation_id=o.conversation_id AND m.active=TRUE "
            +(directoryRequired?"JOIN msgflow_core_employee e ON e.issuer=m.issuer AND e.tenant_id=m.tenant_id AND e.subject_id=m.subject_id AND e.enabled=TRUE ":"")
            +"WHERE o.event_id=? AND o.lease_token=? AND o.lease_until>? AND (EXISTS (SELECT 1 FROM msgflow_core_direct d WHERE d.issuer=o.issuer AND d.tenant_id=o.tenant_id AND d.conversation_id=o.conversation_id AND (m.subject_id=d.first_subject OR m.subject_id=d.second_subject)) "
            +(groupEnabled?"OR EXISTS (SELECT 1 FROM msgflow_core_group g WHERE g.issuer=o.issuer AND g.tenant_id=o.tenant_id AND g.conversation_id=o.conversation_id)":"")+") ORDER BY m.subject_id";
        try(var c=dataSource.getConnection()){
            if(!renewLease(c,claim,now))return Optional.empty();
            var result=new ArrayList<ChatIdentity>();try(var s=c.prepareStatement(sql)){s.setString(1,claim.eventId());s.setString(2,claim.leaseToken());stamp(s,3,now);
                try(var rows=s.executeQuery()){while(rows.next()){if(result.size()>=MessageRefreshQueue.MAX_RECIPIENTS)throw new IllegalStateException("Invalid conversation recipients");result.add(new ChatIdentity(rows.getString(1),rows.getString(2),rows.getString(3)));}}}
            return Optional.of(List.copyOf(result));
        }catch(SQLException failure){throw new IllegalStateException("Refresh recipients unavailable",failure);}
    }
    @Override public boolean complete(Claim claim){return finish(claim,true);}
    @Override public boolean retry(Claim claim){return finish(claim,false);}
    private boolean finish(Claim claim,boolean completed){validate(claim);var now=now();
        String sql=completed?"DELETE FROM msgflow_core_refresh_outbox WHERE event_id=? AND lease_token=? AND lease_until>?":"UPDATE msgflow_core_refresh_outbox SET available_at=?,lease_token=NULL,lease_until=NULL WHERE event_id=? AND lease_token=? AND lease_until>?";
        try(var c=dataSource.getConnection();var s=c.prepareStatement(sql)){int i=1;if(!completed)stamp(s,i++,now.plusSeconds(5));s.setString(i++,claim.eventId());s.setString(i++,claim.leaseToken());stamp(s,i,now);return s.executeUpdate()==1;}
        catch(SQLException failure){throw new IllegalStateException("Refresh completion unavailable",failure);}
    }
    private boolean renewLease(Connection c,Claim claim,Instant now)throws SQLException {
        try(var s=c.prepareStatement("UPDATE msgflow_core_refresh_outbox SET lease_until=GREATEST(lease_until,?) WHERE event_id=? AND lease_token=? AND lease_until>?")){
            stamp(s,1,now.plusSeconds(30));s.setString(2,claim.eventId());s.setString(3,claim.leaseToken());stamp(s,4,now);return s.executeUpdate()==1;
        }
    }
    private Instant now(){return clock.instant().truncatedTo(ChronoUnit.MICROS);}
    private static void stamp(PreparedStatement s,int index,Instant value)throws SQLException{s.setTimestamp(index,Timestamp.from(value),Calendar.getInstance(TimeZone.getTimeZone("UTC")));}
    private static void validate(Claim claim){Objects.requireNonNull(claim);try{if(!UUID.fromString(claim.eventId()).toString().equals(claim.eventId())||!UUID.fromString(claim.leaseToken()).toString().equals(claim.leaseToken()))throw new IllegalArgumentException();}catch(RuntimeException failure){throw new IllegalArgumentException("Invalid refresh claim");}}
}
