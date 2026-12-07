package easy4j.infra.rpc.registry.nacos;

import easy4j.infra.rpc.config.NacosRegistryConfig;
import easy4j.infra.rpc.registry.Event;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "EASY4J_TEST_NACOS", matches = ".+")
class NacosRegistryTest {
    @Test
    void registersDiscoversAndUpdatesInstancesAcrossClients() throws Exception {
        NacosRegistryConfig config = new NacosRegistryConfig();
        config.setServerAddr(System.getenv("EASY4J_TEST_NACOS"));
        config.setGroup("EASY4J_RPC_TEST_" + UUID.randomUUID().toString().replace("-", ""));
        config.setCheckPeriod(100);
        String path = "/e4j/node/echo";
        String key = path + "/127.0.0.1:19000";
        String policy = "/e4j/service/echo/127.0.0.1:19000";
        var events = new LinkedBlockingQueue<Event>();
        try (NacosRegistry reader = new NacosRegistry(config); NacosRegistry provider = new NacosRegistry(config)) {
            reader.start();
            provider.start();
            reader.subscribe(path, events::add);
            try {
                provider.put(key, "first", true);
                assertEvent(events, Event.Type.ADD, "first");
                assertEquals(List.of("echo"), List.copyOf(reader.children("/e4j/node")));
                assertEquals(List.of("127.0.0.1:19000"), List.copyOf(reader.children(path)));
                assertEquals("first", reader.get(key));

                provider.put(key, "second", true);
                assertEvent(events, Event.Type.UPDATE, "second");
                provider.put(policy, "weight", false);
                assertEquals("weight", reader.get(policy));

                provider.delete(key);
                assertEvent(events, Event.Type.REMOVE, "second");
                assertFalse(reader.exists(key));
                assertEquals("weight", reader.get(policy));
            } finally {
                provider.delete(policy);
            }
        }
    }

    private static void assertEvent(LinkedBlockingQueue<Event> events, Event.Type type, String value)
            throws InterruptedException {
        Event event = events.poll(10, TimeUnit.SECONDS);
        assertNotNull(event);
        assertEquals(type, event.type());
        assertEquals(value, event.data());
    }
}
