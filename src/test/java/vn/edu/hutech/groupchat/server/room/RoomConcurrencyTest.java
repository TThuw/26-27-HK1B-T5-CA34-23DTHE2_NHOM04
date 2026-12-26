package vn.edu.hutech.groupchat.server.room;

import com.google.gson.JsonObject;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import static org.junit.jupiter.api.Assertions.*;
import vn.edu.hutech.groupchat.common.ChatMessage;
import vn.edu.hutech.groupchat.common.Protocol;
import vn.edu.hutech.groupchat.common.RoomInfo;
import vn.edu.hutech.groupchat.common.WireMessage;
import vn.edu.hutech.groupchat.server.ClientSession;
import vn.edu.hutech.groupchat.server.storage.MessageRepository;
import vn.edu.hutech.groupchat.server.storage.RoomRepository;

@Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class RoomConcurrencyTest {
    private static final class FakeStore implements RoomRepository, MessageRepository {
        final List<RoomInfo> rooms = new ArrayList<>();
        final List<ChatMessage> messages = new ArrayList<>();

        public List<RoomInfo> loadRooms() { return List.copyOf(rooms); }

        public RoomInfo createRoom(String name) {
            RoomInfo room = new RoomInfo(rooms.size() + 1, name, 0);
            rooms.add(room);
            return room;
        }

        public ChatMessage saveMessage(long id, String sender, String text, String time) {
            ChatMessage message = new ChatMessage(messages.size() + 1, id, sender, text, time);
            messages.add(message);
            return message;
        }

        public List<ChatMessage> loadHistory(long id) {
            return messages.stream().filter(m -> m.roomId() == id).toList();
        }
    }

    private static final class FakeClientSession implements ClientSession {
        final ConcurrentLinkedQueue<WireMessage> inbox = new ConcurrentLinkedQueue<>();
        final String name;

        FakeClientSession(String name) { this.name = name; }
        public String sessionId() { return "session-" + name; }
        public String nickname() { return name; }
        public boolean send(WireMessage message) { return inbox.add(message); }

        List<WireMessage> live() {
            return inbox.stream().filter(m -> m.type().equals("NEW_MESSAGE")).toList();
        }
    }

    private final FakeStore store = new FakeStore();
    private final RoomManager manager = new RoomManager(store, store);
    private final FakeClientSession a = new FakeClientSession("An");
    private final FakeClientSession b = new FakeClientSession("Bình");
    private final FakeClientSession c = new FakeClientSession("Chi");

    @BeforeEach
    void setup() throws SQLException {
        store.createRoom("Java");
        store.createRoom("DB");
        manager.initialize();
    }

    private void request(FakeClientSession client, String type, long roomId, String expected) {
        JsonObject data = RoomFlowTest.room(roomId);
        if (type.equals("SEND_MESSAGE")) {
            data.addProperty("content", "Sai phòng");
        }
        WireMessage request = Protocol.request(type, data);
        manager.handle(client, request);
        WireMessage reply = client.inbox.stream()
                .filter(m -> request.requestId().equals(m.requestId())).findFirst().orElseThrow();
        if (reply.type().equals("ERROR")) {
            assertEquals(expected, reply.data().get("code").getAsString());
        } else {
            assertEquals(expected, reply.type());
            assertEquals(roomId, reply.data().get("roomId").getAsLong());
        }
    }

    private void send(FakeClientSession client, long id, int sequence) {
        JsonObject data = RoomFlowTest.room(id);
        String content = client.name + "-" + sequence;
        data.addProperty("content", content);
        manager.handle(client, Protocol.response("SEND_MESSAGE", content, data));
    }

    @Test
    void wrongRoomAndDuplicateJoinDoNotChangeMembership() {
        request(a, "JOIN_ROOM", 1, "JOIN_OK");
        request(b, "JOIN_ROOM", 1, "JOIN_OK");
        request(c, "JOIN_ROOM", 2, "JOIN_OK");
        a.inbox.clear();
        c.inbox.clear();
        request(b, "JOIN_ROOM", 1, "ALREADY_IN_ROOM");
        request(b, "JOIN_ROOM", 2, "ALREADY_IN_ROOM");
        for (String type : List.of("LEAVE_ROOM", "GET_HISTORY", "SEND_MESSAGE")) {
            request(b, type, 2, "NOT_IN_ROOM");
        }
        assertTrue(a.inbox.isEmpty());
        assertTrue(c.inbox.isEmpty());
        assertTrue(store.messages.isEmpty());
        assertEquals(List.of(new RoomInfo(1, "Java", 2), new RoomInfo(2, "DB", 1)), manager.snapshot());
    }

    @Test
    void disconnectTwiceStopsDeliveryAndLeavesTheRoomReusable() {
        request(a, "JOIN_ROOM", 1, "JOIN_OK");
        request(b, "JOIN_ROOM", 1, "JOIN_OK");
        request(c, "JOIN_ROOM", 2, "JOIN_OK");
        b.inbox.clear();
        c.inbox.clear();
        manager.disconnect(b);
        manager.disconnect(b);
        assertEquals(1, manager.snapshot().getFirst().memberCount());
        send(a, 1, 1);
        assertTrue(b.inbox.isEmpty());
        assertTrue(c.inbox.isEmpty());
        assertEquals(1, a.live().size());
        request(b, "JOIN_ROOM", 2, "JOIN_OK");
        assertEquals(2, manager.snapshot().getLast().memberCount());
    }

    // Release both workers together. Propagate assertion failures and bound deadlock time.
    private static void race(Runnable left, Runnable right) throws Exception {
        var ready = new CountDownLatch(2);
        var pool = Executors.newFixedThreadPool(2, Thread.ofPlatform().daemon().factory());
        try {
            var tasks = List.of(left, right).stream().map(action -> pool.submit(() -> {
                ready.countDown();
                assertTrue(ready.await(2, TimeUnit.SECONDS));
                action.run();
                return null;
            })).toList();
            for (var task : tasks) {
                task.get(4, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(1, TimeUnit.SECONDS));
        }
    }

    private WireMessage create(String name) {
        JsonObject data = new JsonObject();
        data.addProperty("roomName", name);
        return Protocol.request("CREATE_ROOM", data);
    }

    @Test
    void competingCreatesPersistOneNormalizedName() throws Exception {
        WireMessage first = create("  Chat  ");
        WireMessage second = create("cHAT");
        race(() -> manager.handle(a, first), () -> manager.handle(b, second));
        List<WireMessage> replies = List.of(a.inbox.remove(), b.inbox.remove());
        assertEquals(List.of("CREATE_OK", "ERROR"), replies.stream().map(WireMessage::type).sorted().toList());
        WireMessage error = replies.stream().filter(m -> m.type().equals("ERROR")).findFirst().orElseThrow();
        assertEquals("ROOM_NAME_TAKEN", error.data().get("code").getAsString());
        assertEquals(3, store.rooms.size());
        assertEquals(store.rooms, manager.snapshot());
    }

    private void sendRange(FakeClientSession client, int count) {
        for (int i = 0; i < count; i++) {
            send(client, 1, i);
        }
    }

    @Test
    void concurrentSendersSeeEachSavedMessageOnceInStorageOrder() throws Exception {
        request(a, "JOIN_ROOM", 1, "JOIN_OK");
        request(b, "JOIN_ROOM", 1, "JOIN_OK");
        request(c, "JOIN_ROOM", 2, "JOIN_OK");
        c.inbox.clear();
        race(() -> sendRange(a, 50), () -> sendRange(b, 50));
        List<ChatMessage> saved = store.loadHistory(1);
        assertEquals(100, saved.size());
        assertEquals(100, saved.stream().map(ChatMessage::content).distinct().count());
        assertTrue(store.loadHistory(2).isEmpty());
        assertTrue(c.inbox.isEmpty());
        for (FakeClientSession client : List.of(a, b)) {
            List<WireMessage> delivered = client.live();
            assertEquals(saved.size(), delivered.size());
            for (int i = 0; i < saved.size(); i++) {
                ChatMessage message = saved.get(i);
                assertEquals(Protocol.GSON.toJsonTree(message), delivered.get(i).data());
                String expectedId = client.name.equals(message.sender()) ? message.content() : null;
                assertEquals(expectedId, delivered.get(i).requestId());
            }
        }
    }

    @Test
    void joinDuringBroadcastHasNoGapOrDuplicateAcrossHistoryBoundary() throws Exception {
        request(a, "JOIN_ROOM", 1, "JOIN_OK");
        sendRange(a, 105);
        race(() -> request(b, "JOIN_ROOM", 1, "JOIN_OK"), () -> {
            for (int i = 105; i < 125; i++) {
                send(a, 1, i);
            }
        });
        send(a, 1, 125);
        WireMessage joined = b.inbox.remove();
        assertEquals("JOIN_OK", joined.type());
        List<ChatMessage> received = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            WireMessage batch = b.inbox.remove();
            assertEquals("HISTORY", batch.type());
            assertEquals(joined.requestId(), batch.requestId());
            assertEquals(i, batch.data().get("batchIndex").getAsInt());
            assertEquals(i == 1, batch.data().get("done").getAsBoolean());
            for (var item : batch.data().getAsJsonArray("messages")) {
                received.add(Protocol.GSON.fromJson(item, ChatMessage.class));
            }
        }
        assertFalse(b.inbox.isEmpty());
        for (WireMessage live : b.inbox) {
            assertEquals("NEW_MESSAGE", live.type());
            assertNull(live.requestId());
            received.add(Protocol.GSON.fromJson(live.data(), ChatMessage.class));
        }
        assertEquals(126, received.size());
        assertEquals(store.loadHistory(1), received);
    }

    @Test
    void repeatedJoinLeaveDuringSendsKeepsOtherRoomIsolated() throws Exception {
        request(a, "JOIN_ROOM", 1, "JOIN_OK");
        request(c, "JOIN_ROOM", 2, "JOIN_OK");
        c.inbox.clear();
        race(() -> sendRange(a, 40), () -> {
            for (int i = 0; i < 20; i++) {
                request(b, "JOIN_ROOM", 1, "JOIN_OK");
                request(b, "LEAVE_ROOM", 1, "LEAVE_OK");
            }
        });
        assertEquals(List.of(new RoomInfo(1, "Java", 1), new RoomInfo(2, "DB", 1)), manager.snapshot());
        boolean inside = false;
        for (WireMessage message : b.inbox) {
            switch (message.type()) {
                case "JOIN_OK" -> { assertFalse(inside); inside = true; }
                case "LEAVE_OK" -> { assertTrue(inside); inside = false; }
                case "NEW_MESSAGE", "HISTORY" -> assertTrue(inside);
                default -> fail("Unexpected message: " + message.type());
            }
        }
        assertFalse(inside);
        assertEquals(40, a.live().size());
        assertTrue(c.inbox.isEmpty());
    }
}
