package vn.edu.hutech.groupchat.server.room;

import com.google.gson.JsonObject;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import vn.edu.hutech.groupchat.common.ChatMessage;
import vn.edu.hutech.groupchat.common.Protocol;
import vn.edu.hutech.groupchat.common.RoomInfo;
import vn.edu.hutech.groupchat.common.WireMessage;
import vn.edu.hutech.groupchat.server.ClientSession;
import vn.edu.hutech.groupchat.server.storage.SqliteStore;

class RoomFlowTest {
    record Client(String sessionId, String nickname, List<WireMessage> inbox) implements ClientSession {
        Client(String name) {
            this("session-" + name, name, new ArrayList<>());
        }

        public boolean send(WireMessage message) {
            return inbox.add(Protocol.decode(Protocol.encode(message)));
        }
    }

    final Client a = new Client("An");
    final Client b = new Client("Bình");
    RoomManager manager;
    SqliteStore store;

    @BeforeEach
    void setup(@TempDir Path dir) throws SQLException {
        store = new SqliteStore(dir.resolve("chat.db"));
        store.initialize();
        manager = new RoomManager(store, store);
        manager.initialize();
    }

    WireMessage call(Client client, String type, JsonObject data) {
        WireMessage request = Protocol.request(type, data);
        int start = client.inbox.size();
        manager.handle(client, request);
        WireMessage first = client.inbox.get(start);
        assertEquals(request.requestId(), first.requestId());
        return first;
    }

    static JsonObject room(long id) {
        JsonObject data = new JsonObject();
        data.addProperty("roomId", id);
        return data;
    }

    WireMessage create(String name) {
        JsonObject data = new JsonObject();
        data.addProperty("roomName", name);
        return call(a, "CREATE_ROOM", data);
    }

    static void error(String code, WireMessage message) {
        assertEquals("ERROR", message.type());
        assertEquals(code, message.data().get("code").getAsString());
    }

    @Test
    void createListLeaveAndReload() throws SQLException {
        WireMessage created = create("  Java  ");
        assertEquals("CREATE_OK", created.type());
        assertEquals(new RoomInfo(1, "Java", 0), Protocol.GSON.fromJson(created.data(), RoomInfo.class));
        error("ROOM_NAME_TAKEN", create("jAvA"));
        assertEquals("JOIN_OK", call(a, "JOIN_ROOM", room(1)).type());
        WireMessage empty = a.inbox.getLast();
        assertEquals("HISTORY", empty.type());
        assertTrue(empty.data().getAsJsonArray("messages").isEmpty());
        assertTrue(empty.data().get("done").getAsBoolean());
        WireMessage list = call(b, "LIST_ROOMS", new JsonObject());
        assertEquals("ROOM_LIST", list.type());
        assertEquals(1, list.data().getAsJsonArray("rooms").get(0).getAsJsonObject()
                .get("memberCount").getAsInt());
        assertEquals("LEAVE_OK", call(a, "LEAVE_ROOM", room(1)).type());
        manager.initialize();
        assertEquals(List.of(new RoomInfo(1, "Java", 0)), manager.snapshot());
    }

    @Test
    void rejectBadRequestsAndWrongRoom() {
        for (String name : List.of(" ", "a".repeat(51), "a\nb")) {
            error("INVALID_ROOM_NAME", create(name));
        }
        JsonObject bad = new JsonObject();
        bad.addProperty("roomId", 1.5);
        error("BAD_REQUEST", call(a, "JOIN_ROOM", bad));
        error("ROOM_NOT_FOUND", call(a, "JOIN_ROOM", room(1)));
        create("One");
        create("Two");
        call(b, "JOIN_ROOM", room(1));
        WireMessage join = call(a, "JOIN_ROOM", room(1));
        assertEquals(Protocol.GSON.toJsonTree(List.of("An", "Bình")), join.data().get("members"));
        error("ALREADY_IN_ROOM", call(a, "JOIN_ROOM", room(2)));
        error("NOT_IN_ROOM", call(a, "LEAVE_ROOM", room(2)));
        assertEquals("LEAVE_OK", call(a, "LEAVE_ROOM", room(1)).type());
        assertEquals("JOIN_OK", call(a, "JOIN_ROOM", room(2)).type());
    }

    @Test
    void joinReturnsOrderedBatchesWithOriginalId(@TempDir Path dir) throws SQLException {
        create("Java");
        SqliteStore history = new SqliteStore(dir.resolve("unused.db")) {
            @Override
            public List<ChatMessage> loadHistory(long roomId) {
                return LongStream.rangeClosed(1, 201)
                        .mapToObj(i -> new ChatMessage(i, roomId, "An", "hi", "2026-12-22T12:00:00Z"))
                        .toList();
            }
        };
        manager = new RoomManager(store, history);
        manager.initialize();
        a.inbox.clear();
        WireMessage join = call(a, "JOIN_ROOM", room(1));
        assertEquals("JOIN_OK", join.type());
        assertEquals(4, a.inbox.size());
        long next = 1;
        for (int i = 0; i < 3; i++) {
            WireMessage batch = a.inbox.get(i + 1);
            assertEquals("HISTORY", batch.type());
            assertEquals(join.requestId(), batch.requestId());
            assertEquals(i, batch.data().get("batchIndex").getAsInt());
            assertEquals(i == 2, batch.data().get("done").getAsBoolean());
            var messages = batch.data().getAsJsonArray("messages");
            assertEquals(i == 2 ? 1 : 100, messages.size());
            for (var message : messages) {
                assertEquals(next++, message.getAsJsonObject().get("id").getAsLong());
            }
        }
    }

    @Test
    void failedSnapshotKeepsSessionOutsideRoom(@TempDir Path dir) throws SQLException {
        create("Java");
        manager = new RoomManager(store, new SqliteStore(dir.resolve("missing.db")));
        manager.initialize();
        error("STORAGE_ERROR", call(a, "JOIN_ROOM", room(1)));
        assertEquals(0, manager.snapshot().getFirst().memberCount());
        error("NOT_IN_ROOM", call(a, "LEAVE_ROOM", room(1)));
    }

    private JsonObject message(long roomId, String content) {
        JsonObject data = room(roomId);
        data.addProperty("content", content);
        data.addProperty("sender", "Fake");
        data.addProperty("timestamp", "Fake");
        return data;
    }

    @Test
    void savesAndDeliversOnceOnlyToCurrentRoom() throws SQLException {
        Client other = new Client("Chi");
        create("Java");
        create("DB");
        call(a, "JOIN_ROOM", room(1));
        call(b, "JOIN_ROOM", room(1));
        call(other, "JOIN_ROOM", room(2));
        a.inbox.clear();
        b.inbox.clear();
        other.inbox.clear();

        WireMessage sent = call(a, "SEND_MESSAGE", message(1, "Xin chào!"));
        assertEquals("NEW_MESSAGE", sent.type());
        assertEquals(1, a.inbox.size());
        assertEquals(1, b.inbox.size());
        assertTrue(other.inbox.isEmpty());
        WireMessage received = b.inbox.getFirst();
        assertEquals("NEW_MESSAGE", received.type());
        assertNull(received.requestId());
        assertEquals(sent.data(), received.data());
        ChatMessage saved = Protocol.GSON.fromJson(sent.data(), ChatMessage.class);
        assertEquals("An", saved.sender());
        assertEquals("Xin chào!", saved.content());
        Instant.parse(saved.timestamp());
        assertEquals(List.of(saved), store.loadHistory(1));
        assertTrue(store.loadHistory(2).isEmpty());

        WireMessage history = call(b, "GET_HISTORY", room(1));
        assertEquals("HISTORY", history.type());
        assertEquals(sent.data(), history.data().getAsJsonArray("messages").get(0));
        call(b, "LEAVE_ROOM", room(1));
        b.inbox.clear();
        call(a, "SEND_MESSAGE", message(1, "a".repeat(1000)));
        assertEquals(2, store.loadHistory(1).size());
        assertTrue(b.inbox.isEmpty());
        assertTrue(other.inbox.isEmpty());
    }

    @Test
    void rejectsOutsidersAndInvalidContent() throws SQLException {
        create("Java");
        create("DB");
        call(a, "JOIN_ROOM", room(1));
        error("NOT_IN_ROOM", call(b, "SEND_MESSAGE", message(1, "Hi")));
        error("NOT_IN_ROOM", call(a, "GET_HISTORY", room(2)));
        error("NOT_IN_ROOM", call(a, "SEND_MESSAGE", message(2, "Hi")));
        error("BAD_REQUEST", call(a, "SEND_MESSAGE", room(1)));
        error("INVALID_CONTENT", call(a, "SEND_MESSAGE", message(1, "   ")));
        error("INVALID_CONTENT", call(a, "SEND_MESSAGE", message(1, "a".repeat(1001))));
        assertTrue(store.loadHistory(1).isEmpty());
        assertTrue(store.loadHistory(2).isEmpty());
    }

    private static void assertChange(Client observer, String event, String actor, String... names) {
        JsonObject change = room(1);
        change.addProperty("event", event);
        change.addProperty("nickname", actor);
        JsonObject members = room(1);
        members.add("members", Protocol.GSON.toJsonTree(names));
        assertEquals(List.of(Protocol.event("ROOM_EVENT", change),
                Protocol.event("MEMBERS", members)), observer.inbox);
        observer.inbox.clear();
    }

    @Test
    void listsOnlyCurrentMembersAndRejectsOutsiders() {
        create("Java");
        create("DB");
        call(b, "JOIN_ROOM", room(1));
        call(a, "JOIN_ROOM", room(1));
        b.inbox.clear();
        WireMessage members = call(a, "LIST_MEMBERS", room(1));
        assertEquals("MEMBERS", members.type());
        assertEquals(1, members.data().get("roomId").getAsLong());
        assertEquals(Protocol.GSON.toJsonTree(List.of("An", "Bình")), members.data().get("members"));
        error("BAD_REQUEST", call(a, "LIST_MEMBERS", new JsonObject()));
        error("NOT_IN_ROOM", call(a, "LIST_MEMBERS", room(2)));
        error("ALREADY_IN_ROOM", call(a, "JOIN_ROOM", room(1)));
        assertTrue(b.inbox.isEmpty());
        call(a, "LEAVE_ROOM", room(1));
        assertChange(b, "LEFT", "An", "Bình");
        error("NOT_IN_ROOM", call(a, "LIST_MEMBERS", room(1)));
        error("NOT_IN_ROOM", call(a, "GET_HISTORY", room(1)));
        assertTrue(b.inbox.isEmpty());
    }

    @Test
    void joinAndLeaveNotifyOnlyOtherMembersInOrder() {
        Client other = new Client("Chi");
        create("Java");
        create("DB");
        call(other, "JOIN_ROOM", room(2));
        call(a, "JOIN_ROOM", room(1));
        other.inbox.clear();
        a.inbox.clear();
        call(b, "JOIN_ROOM", room(1));
        assertEquals(List.of("JOIN_OK", "HISTORY"), b.inbox.stream().map(WireMessage::type).toList());
        assertChange(a, "JOINED", "Bình", "An", "Bình");
        b.inbox.clear();
        assertEquals("LEAVE_OK", call(b, "LEAVE_ROOM", room(1)).type());
        manager.disconnect(b);
        assertEquals(1, b.inbox.size());
        assertChange(a, "LEFT", "Bình", "An");
        assertTrue(other.inbox.isEmpty());
    }

    @Test
    void disconnectNotifiesOnceAndPreservesHistory() throws SQLException {
        Client other = new Client("Chi");
        create("Java");
        create("DB");
        call(other, "JOIN_ROOM", room(2));
        call(a, "JOIN_ROOM", room(1));
        call(b, "JOIN_ROOM", room(1));
        WireMessage sent = call(b, "SEND_MESSAGE", message(1, "Chào"));
        a.inbox.clear();
        b.inbox.clear();
        other.inbox.clear();
        manager.disconnect(b);
        manager.disconnect(b);
        assertChange(a, "DISCONNECTED", "Bình", "An");
        manager.disconnect(a);
        assertTrue(a.inbox.isEmpty());
        assertTrue(b.inbox.isEmpty());
        assertTrue(other.inbox.isEmpty());
        assertEquals(new RoomInfo(1, "Java", 0), manager.snapshot().getFirst());
        assertEquals(sent.data(), Protocol.GSON.toJsonTree(store.loadHistory(1).getFirst()));
    }

    @Test
    void failedHistoryEnqueueDoesNotAnnounceJoin() {
        create("Java");
        call(a, "JOIN_ROOM", room(1));
        a.inbox.clear();
        ClientSession closing = new ClientSession() {
            public String sessionId() { return "closing"; }
            public String nickname() { return "Chi"; }
            public boolean send(WireMessage message) { return !"HISTORY".equals(message.type()); }
        };
        manager.handle(closing, Protocol.request("JOIN_ROOM", room(1)));
        assertEquals(1, manager.snapshot().getFirst().memberCount());
        manager.disconnect(closing);
        assertTrue(a.inbox.isEmpty());
    }

    @Test
    void failedSaveDoesNotBroadcast(@TempDir Path dir) throws SQLException {
        create("Java");
        SqliteStore broken = new SqliteStore(dir.resolve("readonly.db")) {
            @Override
            public List<ChatMessage> loadHistory(long roomId) {
                return List.of();
            }

            @Override
            public ChatMessage saveMessage(long roomId, String sender, String content,
                                           String timestamp) throws SQLException {
                throw new SQLException("Write failed");
            }
        };
        manager = new RoomManager(store, broken);
        manager.initialize();
        call(a, "JOIN_ROOM", room(1));
        call(b, "JOIN_ROOM", room(1));
        a.inbox.clear();
        b.inbox.clear();
        error("STORAGE_ERROR", call(a, "SEND_MESSAGE", message(1, "Hello")));
        assertEquals(1, a.inbox.size());
        assertTrue(b.inbox.isEmpty());
    }
}
