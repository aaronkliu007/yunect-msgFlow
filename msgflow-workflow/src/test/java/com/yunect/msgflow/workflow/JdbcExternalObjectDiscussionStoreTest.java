package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.DiscussionLinkConflictException;
import com.yunect.msgflow.workflow.api.DiscussionLinks.Source;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class JdbcExternalObjectDiscussionStoreTest {
    @Test void revokedMessageAccessPreventsLinkAndRead() throws Exception {
        var db = new JdbcDataSource(); db.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        try (var c = db.getConnection(); var in = getClass().getResourceAsStream("/db/workflow/V6__external_object_discussion.sql")) { RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8)); }
        var allowed=new java.util.concurrent.atomic.AtomicBoolean(true);
        var service=new ExternalObjectDiscussionLinkService(new JdbcExternalObjectDiscussionStore(db),(actor,room,ids)->allowed.get()?java.util.Optional.of(ids.stream().map(x->"visible").toList()):java.util.Optional.empty());
        var actor=new ChatIdentity("https://msgflow.local","chat","alice");
        var target=new com.yunect.msgflow.workflow.api.ExternalObjectDiscussionLinks.Target("https://devflow.test","dev","p","REQUIREMENT",UUID.randomUUID());
        var source=new Source("room",List.of("one"));
        assertTrue(service.link(actor,target,source));assertEquals(source,service.source(actor,target).orElseThrow());
        allowed.set(false);assertTrue(service.source(actor,target).isEmpty());assertFalse(service.link(actor,target,source));
    }
    @Test void separatesTypesProductsAndTenantsAndMakesRetriesIdempotent() throws Exception {
        var db = new JdbcDataSource(); db.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        try (var c = db.getConnection(); var in = getClass().getResourceAsStream("/db/workflow/V6__external_object_discussion.sql")) {
            assertNotNull(in); RunScript.execute(c, new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        var store = new JdbcExternalObjectDiscussionStore(db);
        var actor = new ChatIdentity("https://msgflow.local", "chat-a", "alice"); var id = UUID.randomUUID();
        var req = new JdbcExternalObjectDiscussionStore.Target("https://devflow.test", "dev-a", "p", "REQUIREMENT", id);
        var task = new JdbcExternalObjectDiscussionStore.Target("https://devflow.test", "dev-a", "p", "TASK", id);
        var other = new JdbcExternalObjectDiscussionStore.Target("https://devflow.test", "dev-b", "p", "REQUIREMENT", id);
        var source = new Source("room", List.of("one", "two")); var changed = new Source("room", List.of("one"));
        store.put(actor, req, source); store.put(actor, req, source);
        assertEquals(source, store.find(actor, req).orElseThrow());
        assertTrue(store.find(actor, task).isEmpty()); assertTrue(store.find(actor, other).isEmpty());
        assertTrue(store.find(new ChatIdentity(actor.issuer(), "chat-b", "alice"), req).isEmpty());
        assertThrows(DiscussionLinkConflictException.class, () -> store.put(actor, req, changed));
        assertThrows(IllegalArgumentException.class, () -> store.put(actor, task, new Source("room", List.of("one", "one"))));
        assertThrows(IllegalArgumentException.class, () -> new JdbcExternalObjectDiscussionStore.Target("http://devflow.test", "dev-a", "p", "REQUIREMENT", id));
    }
}
