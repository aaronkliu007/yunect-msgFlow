package com.yunect.msgflow.core;

import com.yunect.msgflow.core.api.ChatIdentity;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class JdbcMessageRefreshQueueTest {
    @Test void groupRefreshUsesCurrentActiveMembersWithinTenant() throws Exception {
        var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=ds.getConnection()){
            for(var path:List.of("/db/core/V1__message_read_model.sql","/db/core/V2__direct_conversation.sql","/db/core/V3__employee_directory.sql","/db/core/V6__message_refresh_outbox.sql","/db/core/V7__group_conversation.sql"))
                try(var in=getClass().getResourceAsStream(path)){assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}
            try(var s=c.createStatement()){
                s.execute("INSERT INTO msgflow_core_group VALUES ('https://id.test','tenant','room','Team','alice')");
                s.execute("INSERT INTO msgflow_core_membership VALUES ('https://id.test','tenant','room','alice',TIMESTAMP '2020-01-01 00:00:00',TRUE,TRUE),('https://id.test','tenant','room','bob',TIMESTAMP '2020-01-01 00:00:00',TRUE,TRUE),('https://id.test','tenant','room','charlie',TIMESTAMP '2020-01-01 00:00:00',TRUE,TRUE),('https://id.test','other','room','outsider',TIMESTAMP '2020-01-01 00:00:00',TRUE,TRUE)");
                s.execute("INSERT INTO msgflow_core_employee VALUES ('https://id.test','tenant','alice','Alice','',TRUE,1),('https://id.test','tenant','bob','Bob','',TRUE,1),('https://id.test','tenant','charlie','Charlie','',TRUE,1)");
            }
        }
        var clock=Clock.fixed(Instant.parse("2026-12-02T03:00:00Z"),ZoneOffset.UTC);
        var alice=new ChatIdentity("https://id.test","tenant","alice");
        new JdbcMessageWriter(ds,clock,true,true).send(alice,"room","m1","私密内容").orElseThrow();
        var queue=new JdbcMessageRefreshQueue(ds,clock,true,true);var claim=queue.claim().orElseThrow();
        assertEquals(List.of("alice","bob","charlie"),queue.recipients(claim).orElseThrow().stream().map(ChatIdentity::subjectId).toList());
        try(var c=ds.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE WHERE subject_id='bob'");s.executeUpdate("UPDATE msgflow_core_employee SET enabled=FALSE WHERE subject_id='charlie'");}
        assertEquals(List.of(alice),queue.recipients(claim).orElseThrow());
        var refreshed=new JdbcMessageRefreshQueue(ds,Clock.offset(clock,Duration.ofSeconds(20)),true,true);
        assertEquals(List.of(alice),refreshed.recipients(claim).orElseThrow());
        assertEquals(List.of(alice),queue.recipients(claim).orElseThrow()); // A slower clock must not shorten the renewed lease.
        assertTrue(new JdbcMessageRefreshQueue(ds,Clock.offset(clock,Duration.ofSeconds(31)),true,true).claim().isEmpty());
        var expired=new JdbcMessageRefreshQueue(ds,Clock.offset(clock,Duration.ofSeconds(51)),true,true);
        var renewed=expired.claim().orElseThrow();assertFalse(expired.complete(claim));assertTrue(expired.complete(renewed));assertTrue(expired.claim().isEmpty());
    }
    @Test void leaseRetryAndMembershipChangesAreEnforcedWithoutExposingMessageContents() throws Exception {
        var ds=new JdbcDataSource();ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=ds.getConnection()){
            for(var path:List.of("/db/core/V1__message_read_model.sql","/db/core/V2__direct_conversation.sql","/db/core/V3__employee_directory.sql","/db/core/V6__message_refresh_outbox.sql"))
                try(var in=getClass().getResourceAsStream(path)){assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}
            try(var s=c.createStatement()){
                s.execute("INSERT INTO msgflow_core_membership VALUES ('https://id.test','tenant','room','alice',TIMESTAMP '2020-01-01 00:00:00',TRUE,TRUE),('https://id.test','tenant','room','bob',TIMESTAMP '2020-01-01 00:00:00',TRUE,TRUE)");
                s.execute("INSERT INTO msgflow_core_employee VALUES ('https://id.test','tenant','alice','Alice','',TRUE,1),('https://id.test','tenant','bob','Bob','',TRUE,1)");
                s.execute("INSERT INTO msgflow_core_direct VALUES ('pair','https://id.test','tenant','alice','bob','room')");
                s.execute("INSERT INTO msgflow_core_employee VALUES ('https://id.test','tenant','extra','Extra','',TRUE,1)");
                s.execute("INSERT INTO msgflow_core_membership VALUES ('https://id.test','tenant','room','extra',TIMESTAMP '2020-01-01 00:00:00',TRUE,TRUE)");
            }
        }
        var instant=Instant.parse("2026-12-02T03:00:00Z");var now=Clock.fixed(instant,ZoneOffset.UTC);
        var actor=new ChatIdentity("https://id.test","tenant","alice");new JdbcMessageWriter(ds,now,true,true).send(actor,"room","m1","私密内容").orElseThrow();
        var queue=new JdbcMessageRefreshQueue(ds,now,true);var claim=queue.claim().orElseThrow();
        assertTrue(queue.claim().isEmpty());assertFalse(claim.toString().contains("私密内容"));
        assertEquals(Set.of("alice","bob"),queue.recipients(claim).orElseThrow().stream().map(ChatIdentity::subjectId).collect(java.util.stream.Collectors.toSet()));
        try(var c=ds.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_employee SET enabled=FALSE WHERE subject_id='bob'");}
        assertEquals(List.of(actor),queue.recipients(claim).orElseThrow());
        var later=new JdbcMessageRefreshQueue(ds,Clock.fixed(instant.plusSeconds(31),ZoneOffset.UTC),true);var again=later.claim().orElseThrow();
        assertEquals(claim.eventId(),again.eventId());assertNotEquals(claim.leaseToken(),again.leaseToken());assertFalse(later.complete(claim));
        assertTrue(later.retry(again));assertTrue(later.claim().isEmpty());
        var retry=new JdbcMessageRefreshQueue(ds,Clock.fixed(instant.plusSeconds(37),ZoneOffset.UTC),true);var finalClaim=retry.claim().orElseThrow();
        assertTrue(retry.complete(finalClaim));assertTrue(retry.claim().isEmpty());
    }
}
