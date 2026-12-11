package com.yunect.msgflow.im;

import com.yunect.msgflow.core.*;
import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.MessageRefreshQueue;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RefreshDeliveryIntegrationTest {
    @Test void schedulerRetriesCommittedMessageAndRechecksEnabledRecipients() throws Exception {
        var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=ds.getConnection()){
            for(var path:List.of("/db/core/V1__message_read_model.sql","/db/core/V2__direct_conversation.sql","/db/core/V3__employee_directory.sql","/db/core/V6__message_refresh_outbox.sql"))
                try(var input=getClass().getResourceAsStream(path)){assertNotNull(input);RunScript.execute(c,new InputStreamReader(input,StandardCharsets.UTF_8));}
            try(var s=c.createStatement()){
                s.execute("INSERT INTO msgflow_core_membership VALUES ('https://id.test','tenant','room','alice',TIMESTAMP '2020-01-01 00:00:00',TRUE,TRUE),('https://id.test','tenant','room','bob',TIMESTAMP '2020-01-01 00:00:00',TRUE,TRUE)");
                s.execute("INSERT INTO msgflow_core_employee VALUES ('https://id.test','tenant','alice','Alice','',TRUE,1),('https://id.test','tenant','bob','Bob','',TRUE,1)");
                s.execute("INSERT INTO msgflow_core_direct VALUES ('pair','https://id.test','tenant','alice','bob','room')");
            }
        }
        var now=new AtomicReference<>(Instant.parse("2026-12-02T03:00:00Z"));
        Clock clock=new Clock(){public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId zone){return this;}public Instant instant(){return now.get();}};
        var alice=new ChatIdentity("https://id.test","tenant","alice");
        new JdbcMessageWriter(ds,clock,true,true).send(alice,"room","m1","私密正文").orElseThrow();
        var retried=new CountDownLatch(1);var delivered=new CountDownLatch(1);var sent=Collections.synchronizedList(new ArrayList<ChatIdentity>());
        var coreQueue=new JdbcMessageRefreshQueue(ds,clock,true);
        MessageRefreshQueue queue=new MessageRefreshQueue(){
            public Optional<Claim> claim(){return coreQueue.claim();}
            public Optional<List<ChatIdentity>> recipients(Claim claim){return coreQueue.recipients(claim);}
            public boolean complete(Claim claim){return coreQueue.complete(claim);}
            public boolean retry(Claim claim){boolean result=coreQueue.retry(claim);retried.countDown();return result;}
        };
        var dispatcher=new RefreshDispatcher(queue,recipient->{
            if(retried.getCount()>0)throw new IllegalStateException("network unavailable");
            sent.add(recipient);delivered.countDown();
        });
        var scheduler=new ThreadPoolTaskScheduler();scheduler.setPoolSize(1);scheduler.initialize();
        var polling=new RefreshPolling(dispatcher,scheduler,Duration.ofMillis(100),10);
        try {
            polling.start();assertTrue(retried.await(3,TimeUnit.SECONDS));
            try(var c=ds.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_employee SET enabled=FALSE WHERE subject_id='bob'");}
            now.set(now.get().plusSeconds(6));assertTrue(delivered.await(3,TimeUnit.SECONDS));
            assertEquals(List.of(alice),sent);
        } finally {polling.stop();scheduler.shutdown();}
    }
    @Test void groupMessageRefreshSkipsMemberRemovedDuringDelivery() throws Exception {
        var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=ds.getConnection()){
            for(var path:List.of("/db/core/V1__message_read_model.sql","/db/core/V2__direct_conversation.sql","/db/core/V3__employee_directory.sql","/db/core/V6__message_refresh_outbox.sql","/db/core/V7__group_conversation.sql"))
                try(var input=getClass().getResourceAsStream(path)){assertNotNull(input);RunScript.execute(c,new InputStreamReader(input,StandardCharsets.UTF_8));}
            try(var s=c.createStatement()){
                s.execute("INSERT INTO msgflow_core_group VALUES ('https://id.test','tenant','room','Team','alice')");
                s.execute("INSERT INTO msgflow_core_membership VALUES ('https://id.test','tenant','room','alice',TIMESTAMP '2020-01-01 00:00:00',TRUE,TRUE),('https://id.test','tenant','room','bob',TIMESTAMP '2020-01-01 00:00:00',TRUE,TRUE),('https://id.test','tenant','room','charlie',TIMESTAMP '2020-01-01 00:00:00',TRUE,TRUE)");
                s.execute("INSERT INTO msgflow_core_employee VALUES ('https://id.test','tenant','alice','Alice','',TRUE,1),('https://id.test','tenant','bob','Bob','',TRUE,1),('https://id.test','tenant','charlie','Charlie','',TRUE,1)");
            }
        }
        var clock=Clock.fixed(Instant.parse("2026-12-02T03:00:00Z"),ZoneOffset.UTC);var alice=new ChatIdentity("https://id.test","tenant","alice");
        new JdbcMessageWriter(ds,clock,true,true).send(alice,"room","message","私密正文").orElseThrow();
        var sent=new ArrayList<ChatIdentity>();var dispatcher=new RefreshDispatcher(new JdbcMessageRefreshQueue(ds,clock,true,true),recipient->{
            sent.add(recipient);if(recipient.equals(alice))try(var c=ds.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE WHERE subject_id='bob'");}catch(java.sql.SQLException failure){throw new IllegalStateException(failure);}
        });
        assertEquals(RefreshDispatcher.Result.DELIVERED,dispatcher.deliverOne());
        assertEquals(List.of(alice,new ChatIdentity("https://id.test","tenant","charlie")),sent);
        assertEquals(RefreshDispatcher.Result.IDLE,dispatcher.deliverOne());
    }
    @Test void committedMessageIsRetriedWithoutContentAndDisabledRecipientIsSkipped() throws Exception {
        var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=ds.getConnection()){
            for(var path:List.of("/db/core/V1__message_read_model.sql","/db/core/V2__direct_conversation.sql","/db/core/V3__employee_directory.sql","/db/core/V6__message_refresh_outbox.sql"))
                try(var input=getClass().getResourceAsStream(path)){assertNotNull(input);RunScript.execute(c,new InputStreamReader(input,StandardCharsets.UTF_8));}
            try(var s=c.createStatement()){
                s.execute("INSERT INTO msgflow_core_membership VALUES ('https://id.test','tenant','room','alice',TIMESTAMP '2020-01-01 00:00:00',TRUE,TRUE),('https://id.test','tenant','room','bob',TIMESTAMP '2020-01-01 00:00:00',TRUE,TRUE)");
                s.execute("INSERT INTO msgflow_core_employee VALUES ('https://id.test','tenant','alice','Alice','',TRUE,1),('https://id.test','tenant','bob','Bob','',TRUE,1)");
                s.execute("INSERT INTO msgflow_core_direct VALUES ('pair','https://id.test','tenant','alice','bob','room')");
            }
        }
        var now=Instant.parse("2026-12-02T03:00:00Z");var clock=Clock.fixed(now,ZoneOffset.UTC);var alice=new ChatIdentity("https://id.test","tenant","alice");
        new JdbcMessageWriter(ds,clock,true,true).send(alice,"room","m1","私密正文").orElseThrow();
        var queue=new JdbcMessageRefreshQueue(ds,clock,true);var first=new RefreshDispatcher(queue,recipient->{throw new IllegalStateException("network uncertain");});
        assertEquals(RefreshDispatcher.Result.RETRY_SCHEDULED,first.deliverOne());assertEquals(RefreshDispatcher.Result.IDLE,first.deliverOne());
        try(var c=ds.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_employee SET enabled=FALSE WHERE subject_id='bob'");}
        var sent=new ArrayList<ChatIdentity>();var later=new JdbcMessageRefreshQueue(ds,Clock.fixed(now.plusSeconds(6),ZoneOffset.UTC),true);
        var recovered=new RefreshDispatcher(later,sent::add);assertEquals(RefreshDispatcher.Result.DELIVERED,recovered.deliverOne());assertEquals(List.of(alice),sent);
        assertEquals(RefreshDispatcher.Result.IDLE,recovered.deliverOne());assertEquals("私密正文",new JdbcMessageAccess(ds,true).readVisiblePreview(alice,"room","m1").orElseThrow());
        try(var c=ds.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_employee SET enabled=TRUE WHERE subject_id='bob'");}
        var laterClock=Clock.fixed(now.plusSeconds(7),ZoneOffset.UTC);new JdbcMessageWriter(ds,laterClock,true,true).send(alice,"room","m2","第二条").orElseThrow();
        var sentDuringChange=new ArrayList<ChatIdentity>();var during=new RefreshDispatcher(new JdbcMessageRefreshQueue(ds,laterClock,true),recipient->{
            sentDuringChange.add(recipient);try(var c=ds.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_employee SET enabled=FALSE WHERE subject_id='bob'");}catch(java.sql.SQLException failure){throw new IllegalStateException(failure);}
        });
        assertEquals(RefreshDispatcher.Result.DELIVERED,during.deliverOne());assertEquals(List.of(alice),sentDuringChange);
    }
}
