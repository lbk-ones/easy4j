package easy4j.infra.rpc.registry.jdbc;

import easy4j.infra.rpc.registry.Event;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class JdbcRegistryTest {
    @Test
    void initializesSchemaAndPublishesExactPathChanges() throws Exception {
        String url = "jdbc:h2:mem:rpc_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        JdbcOperate jdbc = new JdbcOperate(url, "sa", "");
        try (JdbcRegistry reader = new JdbcRegistry(jdbc, 20); JdbcRegistry writer = new JdbcRegistry(jdbc, 20)) {
            reader.start();
            writer.start();
            var events = new LinkedBlockingQueue<Event>();
            String path = "/e4j/node/order_test";
            String key = path + "/127.0.0.1:9000";
            reader.subscribe(path, events::add);
            writer.put("/e4j/node/order-test/127.0.0.1:9001", "other", false);
            writer.put(key, "first", true);
            assertEquals(List.of("127.0.0.1:9000"), List.copyOf(reader.children(path)));
            assertEquals(Set.of("order_test", "order-test"), Set.copyOf(reader.children("/e4j/node")));
            assertEquals("first", reader.get(key));
            assertEvent(events, key, Event.Type.ADD, "first");

            writer.put(key, "second", true);
            assertEvent(events, key, Event.Type.UPDATE, "second");
            assertTrue(reader.exists(key));

            writer.delete(key);
            assertEvent(events, key, Event.Type.REMOVE, "second");
            assertFalse(reader.exists(key));

            writer.put(key, "temporary", true);
            writer.put(path + "/persistent", "policy", false);
            writer.close();
            assertNull(reader.get(key));
            assertEquals("policy", reader.get(path + "/persistent"));
        }
    }

    private static void assertEvent(LinkedBlockingQueue<Event> events, String key, Event.Type type, String value)
            throws InterruptedException {
        Event event = events.poll(5, TimeUnit.SECONDS);
        assertNotNull(event);
        assertEquals(key, event.path());
        assertEquals(type, event.type());
        assertEquals(value, event.data());
    }
}
