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

/** HH03: actual TCP server, multiple HISTORY batches and SQLite restart. */
class Hh03HistoryRestartTest {
    @TempDir Path tempDir;

    @Test void keepsTwoRoomsAndAllBatchesAfterServerRestart() throws Exception {
        Path database = tempDir.resolve("hh03.db");
        List<ChatMessage> expectedA = new ArrayList<>();
        long roomA, roomB;
        ChatMessage expectedB;
        try (RunningServer first = new RunningServer(database);
             Client client = new Client(first.port())) {
            client.login("Huy");
            roomA = client.create("Phòng Java");
            roomB = client.create("Phòng CSDL");
            assertTrue(client.join(roomA).isEmpty());
            for (int i = 1; i <= 105; i++) {
                expectedA.add(client.send(roomA, "Tin tiếng Việt số " + i));
            }
            client.leave(roomA);
            assertTrue(client.join(roomB).isEmpty());
            expectedB = client.send(roomB, "Chỉ phòng CSDL");
            client.leave(roomB);
        }
        try (RunningServer restarted = new RunningServer(database);
             Client client = new Client(restarted.port())) {
            client.login("Huy");
            assertEquals(expectedA, client.join(roomA));
            assertTrue(client.batches > 1, "Expected multiple HISTORY batches");
            ChatMessage live = client.send(roomA, "Tin mới sau restart");
            assertTrue(live.id() > expectedB.id());
            assertEquals("Huy", live.sender());
            assertEquals("Tin mới sau restart", live.content());
            client.leave(roomA);
            assertEquals(List.of(expectedB), client.join(roomB));
            client.leave(roomB);
            expectedA.add(live);
            assertEquals(expectedA, client.join(roomA));
        }
    }

    private static final class RunningServer implements AutoCloseable {
        private final ChatServer server;
        private final Thread thread;
        private final AtomicReference<Throwable> error = new AtomicReference<>();
        RunningServer(Path database) throws Exception {
            server = new ChatServer(0, database);
            thread = new Thread(() -> {
                try { server.serve(); } catch (Exception ex) { error.set(ex); }
            }, "hh03-real-server");
            thread.setDaemon(true);
            thread.start();
        }
        int port() { return server.port(); }
        @Override public void close() throws InterruptedException {
            server.close();
            thread.join(3000);
            assertFalse(thread.isAlive());
            assertNull(error.get());
        }
    }

    private static final class Client implements AutoCloseable {
        private final Socket socket;
        private final BufferedReader reader;
        private final PrintWriter writer;
        int batches;
        Client(int port) throws IOException {
            socket = new Socket("127.0.0.1", port);
            socket.setSoTimeout(5000);
            reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            writer = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8);
        }
        private WireMessage request(String type, JsonObject data) {
            WireMessage request = Protocol.request(type, data);
            writer.println(Protocol.encode(request));
            return request;
        }
        private WireMessage receive(WireMessage request, String type) throws IOException {
            String line = reader.readLine();
            assertNotNull(line);
            WireMessage response = Protocol.decode(line);
            assertEquals(request.requestId(), response.requestId());
            assertEquals(type, response.type());
            return response;
        }
        void login(String name) throws IOException {
            JsonObject data = new JsonObject(); data.addProperty("nickname", name);
            receive(request("LOGIN", data), "LOGIN_OK");
        }
        long create(String name) throws IOException {
            JsonObject data = new JsonObject(); data.addProperty("roomName", name);
            return receive(request("CREATE_ROOM", data), "CREATE_OK").data().get("roomId").getAsLong();
        }
        private JsonObject room(long id) {
            JsonObject data = new JsonObject(); data.addProperty("roomId", id); return data;
        }
        List<ChatMessage> join(long id) throws IOException {
            WireMessage request = request("JOIN_ROOM", room(id));
            receive(request, "JOIN_OK");
            List<ChatMessage> messages = new ArrayList<>();
            batches = 0;
            for (int i = 0; i < 20; i++) {
                JsonObject batch = receive(request, "HISTORY").data();
                assertEquals(id, batch.get("roomId").getAsLong());
                assertEquals(batches++, batch.get("batchIndex").getAsInt());
                assertTrue(batch.getAsJsonArray("messages").size() <= 100);
                for (JsonElement entry : batch.getAsJsonArray("messages")) {
                    ChatMessage next = Protocol.GSON.fromJson(entry, ChatMessage.class);
                    assertEquals(id, next.roomId());
                    if (!messages.isEmpty()) assertTrue(messages.getLast().id() < next.id());
                    messages.add(next);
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
        @Override public void close() throws IOException { socket.close(); }
    }
}
