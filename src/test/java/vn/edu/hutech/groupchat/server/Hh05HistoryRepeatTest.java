package vn.edu.hutech.groupchat.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vn.edu.hutech.groupchat.common.ChatMessage;
import vn.edu.hutech.groupchat.common.Protocol;
import vn.edu.hutech.groupchat.common.WireMessage;
import static org.junit.jupiter.api.Assertions.*;

/** HH05: real TCP and private SQLite, repeated reloads and batch boundaries. */
class Hh05HistoryRepeatTest {
    @TempDir Path temp;

    @Test void reloadZeroExactly100And101MessagesWithoutDuplicates() throws Exception {
        try (RunningServer server = new RunningServer(temp.resolve("boundaries.db"));
             Peer client = new Peer(server.port())) {
            client.login("Huy");
            long room = client.create("HH05 biên");
            assertEquals(List.of(), client.join(room));
            assertEquals(1, client.batches);
            assertEquals(List.of(), client.history(room));
            List<ChatMessage> expected = new ArrayList<>();
            for (int i = 0; i < 100; i++) expected.add(client.send(room, "Tiếng Việt " + i));
            assertEquals(expected, client.history(room));
            assertEquals(1, client.batches);
            expected.add(client.send(room, "Tiếng Việt 100"));
            for (int i = 0; i < 3; i++) {
                assertEquals(expected, client.history(room), "Reload " + i);
                assertEquals(2, client.batches);
            }
        }
    }

    @Test void repeatedReloadIsolatedAcrossRoomsAndServerRestart() throws Exception {
        Path db = temp.resolve("repeat.db");
        List<ChatMessage> roomA = new ArrayList<>(), roomB = new ArrayList<>();
        long a, b;
        try (RunningServer server = new RunningServer(db); Peer client = new Peer(server.port())) {
            client.login("Huy");
            a = client.create("Java HH05"); b = client.create("SQLite HH05");
            client.join(a);
            roomA.add(client.send(a, "Xin chào, tiếng Việt!"));
            roomA.add(client.send(a, "Xin chào, tiếng Việt!"));
            assertNotEquals(roomA.get(0).id(), roomA.get(1).id(), "Equal content is two messages");
            assertEquals(roomA, client.history(a));
            client.expectError("GET_HISTORY", b, "NOT_IN_ROOM");
            client.leave(a);
            client.join(b);
            roomB.add(client.send(b, "Bí mật phòng B"));
            assertEquals(roomB, client.history(b));
            client.expectError("GET_HISTORY", a, "NOT_IN_ROOM");
        }
        try (RunningServer server = new RunningServer(db); Peer client = new Peer(server.port())) {
            client.login("Huy");
            assertEquals(roomA, client.join(a));
            for (int i = 0; i < 3; i++) assertEquals(roomA, client.history(a));
            ChatMessage fresh = client.send(a, "Sau khởi động lại");
            assertTrue(fresh.id() > roomB.get(0).id());
            roomA.add(fresh);
            assertEquals(roomA, client.history(a));
            client.leave(a);
            assertEquals(roomB, client.join(b));
            for (int i = 0; i < 3; i++) assertEquals(roomB, client.history(b));
        }
    }

    static final class RunningServer implements AutoCloseable {
        private final ChatServer server;
        private final Thread thread;
        private final AtomicReference<Throwable> failure = new AtomicReference<>();
        RunningServer(Path database) throws Exception {
            server = new ChatServer(0, database);
            thread = new Thread(() -> {
                try { server.serve(); } catch (Throwable t) { failure.set(t); }
            }, "hh05-real-server");
            thread.start();
        }
        int port() { return server.port(); }
        @Override public void close() throws InterruptedException {
            server.close();
            thread.join(3000);
            assertFalse(thread.isAlive(), "Server stopped");
            assertTrue(server.isTerminated(), "Client handlers terminated");
            assertNull(failure.get());
        }
    }

    static final class Peer implements AutoCloseable {
        final Socket socket;
        private final BufferedReader in;
        private final PrintWriter out;
        int batches;
        Peer(int port) throws IOException {
            socket = new Socket("127.0.0.1", port);
            socket.setSoTimeout(5000);
            in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            out = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8);
        }
        private WireMessage request(String type, JsonObject data) {
            WireMessage req = Protocol.request(type, data);
            out.println(Protocol.encode(req));
            return req;
        }
        private WireMessage receive(WireMessage req, String type) throws IOException {
            // Ignore unsolicited room events; do not ignore any unexpected correlated response.
            for (int i = 0; i < 200; i++) {
                String line = in.readLine();
                assertNotNull(line);
                WireMessage msg = Protocol.decode(line);
                if (req.requestId().equals(msg.requestId())) {
                    assertEquals(type, msg.type());
                    return msg;
                }
                assertNull(msg.requestId(), "Unexpected correlated response");
            }
            return fail("Missing response");
        }
        void login(String name) throws IOException {
            JsonObject data = new JsonObject(); data.addProperty("nickname", name);
            receive(request("LOGIN", data), "LOGIN_OK");
        }
        long create(String name) throws IOException {
            JsonObject data = new JsonObject(); data.addProperty("roomName", name);
            return receive(request("CREATE_ROOM", data), "CREATE_OK").data().get("roomId").getAsLong();
        }
        static JsonObject room(long id) {
            JsonObject data = new JsonObject(); data.addProperty("roomId", id); return data;
        }
        List<ChatMessage> join(long id) throws IOException {
            WireMessage req = request("JOIN_ROOM", room(id)); receive(req, "JOIN_OK");
            return readHistory(req, id);
        }
        List<ChatMessage> history(long id) throws IOException {
            return readHistory(request("GET_HISTORY", room(id)), id);
        }
        private List<ChatMessage> readHistory(WireMessage req, long id) throws IOException {
            List<ChatMessage> messages = new ArrayList<>();
            batches = 0;
            for (int i = 0; i < 20; i++) {
                JsonObject batch = receive(req, "HISTORY").data();
                assertEquals(id, batch.get("roomId").getAsLong());
                assertEquals(batches++, batch.get("batchIndex").getAsInt());
                assertTrue(batch.getAsJsonArray("messages").size() <= 100);
                for (JsonElement entry : batch.getAsJsonArray("messages")) {
                    ChatMessage message = Protocol.GSON.fromJson(entry, ChatMessage.class);
                    assertEquals(id, message.roomId());
                    if (!messages.isEmpty()) assertTrue(messages.getLast().id() < message.id());
                    messages.add(message);
                }
                if (batch.get("done").getAsBoolean()) return messages;
            }
            return fail("Missing final HISTORY batch");
        }
        ChatMessage send(long id, String content) throws IOException {
            JsonObject data = room(id); data.addProperty("content", content);
            return Protocol.GSON.fromJson(receive(request("SEND_MESSAGE", data), "NEW_MESSAGE").data(), ChatMessage.class);
        }
        void leave(long id) throws IOException { receive(request("LEAVE_ROOM", room(id)), "LEAVE_OK"); }
        void expectError(String type, long id, String code) throws IOException {
            assertEquals(code, receive(request(type, room(id)), "ERROR").data().get("code").getAsString());
        }
        @Override public void close() throws IOException { socket.close(); }
    }
}
