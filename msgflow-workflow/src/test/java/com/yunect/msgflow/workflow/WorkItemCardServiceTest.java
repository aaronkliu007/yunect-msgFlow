package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.MessageWriter;
import com.yunect.msgflow.workflow.api.DiscussionLinks;
import com.yunect.msgflow.workflow.api.WorkItemAuthorization;
import com.yunect.msgflow.workflow.api.WorkItemCards;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorkItemCardServiceTest {
    private final ChatIdentity alice = new ChatIdentity("https://id.test", "tenant", "alice");
    private final ChatIdentity bob = new ChatIdentity("https://id.test", "tenant", "bob");
    private final DiscussionLinks.WorkItem item = new DiscussionLinks.WorkItem("project", UUID.randomUUID());

    @Test void uncertainSendRetriesSameMessageAndNeverCreatesAnotherCard() throws Exception {
        var store = store(); var sent = new AtomicReference<String>(); var calls = new AtomicInteger();
        MessageWriter writer = (actor, room, id, content) -> {
            assertEquals("发布了工作项卡片", content);
            if (sent.get() == null) sent.set(id); else assertEquals(sent.get(), id);
            if (calls.getAndIncrement() == 0) throw new IllegalStateException("response lost");
            return Optional.of(new MessageWriter.Receipt(id, Instant.now()));
        };
        var service = new WorkItemCardService(store, links(), authorization(), writer, (a,c,m) -> Optional.of("visible"), (a,i) -> Optional.empty());
        var pending = service.publish(alice, item).orElseThrow();
        assertEquals(WorkItemCards.Status.PENDING, pending.status());
        assertTrue(service.publish(bob, item).isEmpty());
        var published = service.publish(alice, item).orElseThrow();
        assertEquals(WorkItemCards.Status.PUBLISHED, published.status());
        assertEquals(pending.messageId(), published.messageId());
        assertEquals(published, service.publish(bob, item).orElseThrow());
        assertEquals(2, calls.get());
    }

    @Test void cardIsVisibleOnlyWithCurrentChatAndWorkItemAccess() throws Exception {
        var visible = new AtomicBoolean(false); var allowed = new AtomicBoolean(false); var lookups = new AtomicInteger();
        var service = new WorkItemCardService(store(), links(), authorization(),
            (a,c,id,text) -> Optional.of(new MessageWriter.Receipt(id, Instant.now())),
            (a,c,id) -> visible.get() ? Optional.of("visible") : Optional.empty(),
            (a,i) -> { lookups.incrementAndGet(); return allowed.get() ? Optional.of(new WorkItemCards.Details("敏感标题", "TASK")) : Optional.empty(); });
        var publication = service.publish(alice, item).orElseThrow();
        assertTrue(service.read(bob, "room", publication.messageId()).isEmpty());
        assertEquals(0, lookups.get());
        visible.set(true);
        var restricted = service.read(bob, "room", publication.messageId()).orElseThrow();
        assertTrue(restricted.restricted()); assertNull(restricted.item()); assertNull(restricted.details());
        allowed.set(true);
        var card = service.read(bob, "room", publication.messageId()).orElseThrow();
        assertEquals(item, card.item()); assertEquals("敏感标题", card.details().title());
        allowed.set(false);
        assertTrue(service.read(bob, "room", publication.messageId()).orElseThrow().restricted());
        var otherTenant = new ChatIdentity("https://id.test", "other", "bob");
        assertTrue(service.read(otherTenant, "room", publication.messageId()).isEmpty());
    }

    @Test void concurrentRetriesReserveOnlyOneMessage() throws Exception {
        var messages = java.util.concurrent.ConcurrentHashMap.<String>newKeySet();
        var service = new WorkItemCardService(store(), links(), authorization(),
            (a,c,id,text) -> {messages.add(id);return Optional.of(new MessageWriter.Receipt(id,Instant.now()));},
            (a,c,id) -> Optional.of("visible"),(a,i) -> Optional.empty());
        var start=new java.util.concurrent.CountDownLatch(1);
        try(var executor=java.util.concurrent.Executors.newFixedThreadPool(8)) {
            var tasks=new java.util.ArrayList<java.util.concurrent.Future<WorkItemCards.Publication>>();
            for(int n=0;n<8;n++)tasks.add(executor.submit(()->{start.await();return service.publish(alice,item).orElseThrow();}));
            start.countDown();var ids=new java.util.HashSet<String>();
            for(var task:tasks)ids.add(task.get().messageId());
            assertEquals(1,ids.size());assertEquals(1,messages.size());
            assertEquals(WorkItemCards.Status.PUBLISHED,service.publish(alice,item).orElseThrow().status());
        }
    }
    @Test void unavailableDevFlowNeverReturnsPreviouslyReadDetails() throws Exception {
        var available=new AtomicBoolean(true);
        var service=new WorkItemCardService(store(),links(),authorization(),
            (a,c,id,text)->Optional.of(new MessageWriter.Receipt(id,Instant.now())),(a,c,id)->Optional.of("visible"),
            (a,i)->{if(!available.get())throw new IllegalStateException("unavailable");return Optional.of(new WorkItemCards.Details("secret","TASK"));});
        var id=service.publish(alice,item).orElseThrow().messageId();
        assertEquals("secret",service.read(alice,"room",id).orElseThrow().details().title());
        available.set(false);assertThrows(IllegalStateException.class,()->service.read(alice,"room",id));
    }
    @Test void mismatchedCoreReceiptDoesNotMarkCardPublished() throws Exception {
        var service=new WorkItemCardService(store(),links(),authorization(),
            (a,c,id,text)->Optional.of(new MessageWriter.Receipt("different",Instant.now())),(a,c,id)->Optional.of("visible"),
            (a,i)->Optional.of(new WorkItemCards.Details("secret","TASK")));
        var publication=service.publish(alice,item).orElseThrow();
        assertEquals(WorkItemCards.Status.PENDING,publication.status());
        assertTrue(service.read(alice,"room",publication.messageId()).isEmpty());
    }

    private JdbcWorkItemCardStore store() throws Exception {
        var ds = new JdbcDataSource(); ds.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        try (var c = ds.getConnection(); var stream = getClass().getResourceAsStream("/db/workflow/V3__work_item_card.sql")) {
            assertNotNull(stream); RunScript.execute(c, new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
        return new JdbcWorkItemCardStore(ds);
    }
    private DiscussionLinks links() { return new DiscussionLinks() {
        public boolean link(ChatIdentity a, WorkItem i, Source s) { return true; }
        public Optional<Source> source(ChatIdentity a, WorkItem i) { return Optional.of(new Source("room", List.of("source"))); }
    }; }
    private WorkItemAuthorization authorization() { return new WorkItemAuthorization() {
        public boolean canRead(ChatIdentity a, DiscussionLinks.WorkItem i) { return true; }
        public boolean canLink(ChatIdentity a, DiscussionLinks.WorkItem i) { return true; }
    }; }
}
