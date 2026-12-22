package vn.edu.hutech.groupchat.server.room;

import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;
import vn.edu.hutech.groupchat.common.ChatMessage;
import vn.edu.hutech.groupchat.common.RoomInfo;
import vn.edu.hutech.groupchat.common.WireMessage;
import vn.edu.hutech.groupchat.server.ClientSession;
import vn.edu.hutech.groupchat.server.storage.MessageRepository;
import vn.edu.hutech.groupchat.server.storage.RoomRepository;

class RoomManagerTest {
    private static class FakeStore implements RoomRepository, MessageRepository {
        boolean failRead;

        public List<RoomInfo> loadRooms() throws SQLException {
            if (failRead) {
                throw new SQLException("Read failed");
            }
            return List.of(new RoomInfo(1, "Java", 5), new RoomInfo(2, "DB", 0));
        }

        public RoomInfo createRoom(String name) {
            throw new AssertionError("Unexpected create");
        }

        public List<ChatMessage> loadHistory(long roomId) {
            throw new AssertionError("Unexpected history read");
        }

        public ChatMessage saveMessage(long roomId, String sender,
                                       String content, String timestamp) {
            throw new AssertionError("Unexpected write");
        }
    }

    private record FakeClientSession(String sessionId, String nickname)
            implements ClientSession {
        public boolean send(WireMessage message) {
            throw new AssertionError("Unexpected network message");
        }
    }

    private final FakeStore store = new FakeStore();
    private final RoomManager manager = new RoomManager(store, store);
    private final ClientSession a = new FakeClientSession("a", "An");
    private final ClientSession b = new FakeClientSession("b", "Bình");

    @Test
    void startsWithNoOnlineMembers() throws SQLException {
        manager.initialize();
        assertEquals(List.of(new RoomInfo(1, "Java", 0),
                new RoomInfo(2, "DB", 0)), manager.snapshot());
    }

    @Test
    void enforcesOneRoomPerSession() throws SQLException {
        manager.initialize();
        assertFalse(manager.attach(a, 999));
        assertTrue(manager.attach(a, 1));
        assertFalse(manager.attach(a, 1));
        assertFalse(manager.attach(a, 2));
        assertFalse(manager.detach(a, 2));
        assertTrue(manager.detach(a, 1));
        assertTrue(manager.attach(a, 2));
        assertEquals(0, manager.snapshot().get(0).memberCount());
        assertEquals(1, manager.snapshot().get(1).memberCount());
    }

    @Test
    void repeatedDisconnectKeepsRoomsAndOtherMembers() throws SQLException {
        manager.initialize();
        assertTrue(manager.attach(a, 1));
        assertTrue(manager.attach(b, 2));
        manager.disconnect(a);
        manager.disconnect(a);
        assertEquals(List.of(new RoomInfo(1, "Java", 0),
                new RoomInfo(2, "DB", 1)), manager.snapshot());
        assertTrue(manager.attach(a, 2));
        assertEquals(2, manager.snapshot().get(1).memberCount());
    }

    @Test
    void failedLoadPreservesMembership() throws SQLException {
        manager.initialize();
        assertTrue(manager.attach(a, 1));
        store.failRead = true;
        assertThrows(SQLException.class, manager::initialize);
        assertEquals(1, manager.snapshot().get(0).memberCount());
        assertTrue(manager.detach(a, 1));
    }

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void competingJoinsHaveOneWinner() throws Exception {
        manager.initialize();
        CountDownLatch start = new CountDownLatch(1);
        // A stuck worker must not keep the test JVM alive.
        var pool = Executors.newFixedThreadPool(2, Thread.ofPlatform().daemon().factory());
        try {
            var first = pool.submit(() -> {
                start.await();
                return manager.attach(a, 1);
            });
            var second = pool.submit(() -> {
                start.await();
                return manager.attach(a, 2);
            });
            start.countDown();
            boolean one = first.get(5, TimeUnit.SECONDS);
            boolean two = second.get(5, TimeUnit.SECONDS);
            assertTrue(one != two);
            assertEquals(1, manager.snapshot().stream()
                    .mapToInt(RoomInfo::memberCount).sum());
            assertTrue(manager.detach(a, one ? 1 : 2));
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(1, TimeUnit.SECONDS), "Join workers did not stop");
        }
    }
}
