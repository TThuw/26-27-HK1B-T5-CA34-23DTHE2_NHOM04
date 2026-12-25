package vn.edu.hutech.groupchat.server;

import com.google.gson.JsonObject;
import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import vn.edu.hutech.groupchat.common.Protocol;
import vn.edu.hutech.groupchat.common.WireMessage;

import java.nio.file.Path;
import java.sql.SQLException;
import org.junit.jupiter.api.io.TempDir;

class ChatServerLoginTest {

    @TempDir
    Path tempDir;

    private ChatServer server;
    private Thread serverThread;

    private final AtomicReference<Throwable> serverError =
            new AtomicReference<>();

    @BeforeEach
    void startServer() throws IOException, SQLException {

        server = new ChatServer(
                0, tempDir.resolve("groupchat.db")
        );

        serverThread = new Thread(() -> {
            try {
                server.serve();
            } catch (Exception ex) {
                serverError.set(ex);
            }
        });

        serverThread.setDaemon(true);
        serverThread.start();
    }

    @AfterEach
    void stopServer() throws InterruptedException {
        if (server != null) {
            server.close();
        }

        if (serverThread != null) {
            serverThread.join(3000);
            assertFalse(serverThread.isAlive());
        }

        assertNull(serverError.get());
    }

    @Test
    void multipleClientsCanLogin() throws Exception {
        try (TestClient first = new TestClient(server.port());
             TestClient second = new TestClient(server.port());
             TestClient third = new TestClient(server.port())) {

            WireMessage firstResult = first.login("Minh Thư");

            assertEquals("LOGIN_OK", firstResult.type());

            assertEquals("Minh Thư",
                    firstResult.data()
                            .get("nickname").getAsString());

            assertEquals("LOGIN_OK",
                    second.login("Bob").type());

            assertError(
                    third.login("MINH THƯ"),
                    "NICKNAME_TAKEN"
            );

            assertEquals("LOGIN_OK",
                    third.login("Charlie").type());
        }
    }

    @Test
    void invalidRequestsDoNotCrashConnection() throws Exception {
        try (TestClient client = new TestClient(server.port())) {

            assertError(
                    client.exchange(Protocol.request(
                            "LIST_ROOMS", new JsonObject()
                    )),
                    "NOT_LOGGED_IN"
            );

            assertError(
                    client.login("   "),
                    "INVALID_NICKNAME"
            );

            assertEquals("LOGIN_OK",
                    client.login("Alice").type());

            assertError(
                    client.login("Bob"),
                    "ALREADY_LOGGED_IN"
            );

            assertError(
                    client.exchange(Protocol.request(
                            "UNKNOWN", new JsonObject()
                    )),
                    "BAD_REQUEST"
            );
        }
    }

    @Test
    void nicknameCanBeReusedAfterDisconnect() throws Exception {
        try (TestClient first = new TestClient(server.port())) {
            assertEquals("LOGIN_OK",
                    first.login("Alice").type());
        }

        try (TestClient second = new TestClient(server.port())) {

            long deadline =
                    System.nanoTime() + 3_000_000_000L;

            do {
                WireMessage result = second.login("Alice");

                if ("LOGIN_OK".equals(result.type())) {
                    return;
                }

                assertError(result, "NICKNAME_TAKEN");

                Thread.sleep(25);

            } while (System.nanoTime() < deadline);

            fail("Nickname chưa được giải phóng");
        }
    }

    @Test
    void malformedJsonIsRejected() throws Exception {
        try (TestClient client = new TestClient(server.port())) {
            client.sendRaw("{invalid-json}");

            WireMessage result = client.receive();

            assertError(result, "BAD_REQUEST");
            assertNull(result.requestId());
            assertNull(client.reader.readLine());
        }

        try (TestClient healthy = new TestClient(server.port())) {
            assertEquals("LOGIN_OK",
                    healthy.login("Healthy").type());
        }
    }

    @Test
    void oversizedMessageIsRejected() throws Exception {
        try (TestClient client = new TestClient(server.port())) {

            client.sendRaw("x".repeat(16385));

            WireMessage result = client.receive();

            assertError(result, "BAD_REQUEST");
            assertNull(client.reader.readLine());
        }
    }

    @Test
    void missingRequestIdIsRejected() throws Exception {
        try (TestClient client = new TestClient(server.port())) {

            JsonObject data = new JsonObject();
            data.addProperty("nickname", "Alice");

            WireMessage request = Protocol.event("LOGIN", data);

            WireMessage result = client.exchange(request);

            assertError(result, "BAD_REQUEST");

            assertEquals("LOGIN_OK",
                    client.login("Alice").type());
        }
    }

    @Test
    void oversizedMessageWithoutNewlineIsRejected()
            throws Exception {

        try (TestClient client = new TestClient(server.port())) {

            client.writer.write("x".repeat(16385));
            client.writer.flush();

            WireMessage result = client.receive();

            assertError(result, "BAD_REQUEST");

            assertNull(result.requestId());
            assertNull(client.reader.readLine());
        }
    }

    @Test
    void acceptsMessageAtExactLengthLimit() throws Exception {

        try (TestClient client = new TestClient(server.port())) {

            JsonObject data = new JsonObject();
            data.addProperty("nickname", "Minh Thư");

            WireMessage request =
                    Protocol.request("LOGIN", data);

            String json = Protocol.encode(request);

            String line = json
                    + " ".repeat(16384 - json.length());

            assertEquals(16384, line.length());

            client.sendRaw(line);

            WireMessage result = client.receive();

            assertEquals("LOGIN_OK", result.type());

            assertEquals(
                    request.requestId(),
                    result.requestId()
            );

            assertEquals(
                    "Minh Thư",
                    result.data().get("nickname").getAsString()
            );
        }
    }

    @Test
    void acceptsCrLfLineEnding() throws Exception {

        try (TestClient client = new TestClient(server.port())) {

            JsonObject data = new JsonObject();
            data.addProperty("nickname", "Alice");

            WireMessage request =
                    Protocol.request("LOGIN", data);

            client.writer.write(
                    Protocol.encode(request) + "\r\n"
            );

            client.writer.flush();

            WireMessage result = client.receive();

            assertEquals("LOGIN_OK", result.type());

            assertEquals(
                    request.requestId(),
                    result.requestId()
            );

            assertError(
                    client.login("Bob"),
                    "ALREADY_LOGGED_IN"
            );
        }
    }

    @Test
    void serverShutdownReleasesActiveClients() throws Exception {

        try (TestClient first = new TestClient(server.port());
             TestClient second = new TestClient(server.port())) {

            assertEquals("LOGIN_OK",
                    first.login("Shutdown-A").type());

            assertEquals("LOGIN_OK",
                    second.login("Shutdown-B").type());

            server.close();

            assertTrue(server.isTerminated(),
                    "Server chưa giải phóng toàn bộ luồng Client");

            assertNull(first.reader.readLine());
            assertNull(second.reader.readLine());

            serverThread.join(3000);

            assertFalse(serverThread.isAlive());

            // Đóng Server lần nữa không được phát sinh lỗi.
            assertDoesNotThrow(() -> server.close());
        }
    }

    @Test
    void abruptDisconnectReleasesNicknameAndRoomMembership()
            throws Exception {

        try (TestClient lost = new TestClient(server.port());
             TestClient observer = new TestClient(server.port());
             TestClient replacement = new TestClient(server.port())) {

            assertEquals("LOGIN_OK",
                    lost.login("MT04-Lost").type());

            assertEquals("LOGIN_OK",
                    observer.login("MT04-Observer").type());

            // Tạo phòng.
            JsonObject createData = new JsonObject();
            createData.addProperty("roomName", "MT04-Cleanup");

            WireMessage created = lost.exchange(
                    Protocol.request("CREATE_ROOM", createData)
            );

            assertEquals("CREATE_OK", created.type());

            long roomId = created.data()
                    .get("roomId").getAsLong();

            // Client tham gia phòng.
            JsonObject roomData = new JsonObject();
            roomData.addProperty("roomId", roomId);

            WireMessage joinRequest =
                    Protocol.request("JOIN_ROOM", roomData);

            assertEquals("JOIN_OK",
                    lost.exchange(joinRequest).type());

            WireMessage history = lost.receive();

            assertEquals("HISTORY", history.type());
            assertEquals(joinRequest.requestId(), history.requestId());
            assertTrue(history.data().get("done").getAsBoolean());

            // Xác nhận phòng có một thành viên.
            assertEquals(1, roomMemberCount(observer, roomId));

            // Mô phỏng đóng TCP đột ngột.
            lost.socket.setSoLinger(true, 0);
            lost.socket.close();

            // Chờ Server xử lý cleanup.
            long deadline = System.nanoTime()
                    + 5_000_000_000L;

            while (roomMemberCount(observer, roomId) != 0
                    && System.nanoTime() < deadline) {
                Thread.sleep(25);
            }

            assertEquals(0, roomMemberCount(observer, roomId),
                    "Thành viên chưa được xóa khỏi phòng");

            // Kiểm tra nickname đã được giải phóng.
            deadline = System.nanoTime() + 5_000_000_000L;

            WireMessage result;

            do {
                result = replacement.login("MT04-Lost");

                if ("LOGIN_OK".equals(result.type())) {
                    break;
                }

                assertError(result, "NICKNAME_TAKEN");
                Thread.sleep(25);

            } while (System.nanoTime() < deadline);

            assertEquals("LOGIN_OK", result.type(),
                    "Nickname chưa được giải phóng");

            // Client còn lại vẫn sử dụng Server bình thường.
            WireMessage rooms = observer.exchange(
                    Protocol.request("LIST_ROOMS", new JsonObject())
            );

            assertEquals("ROOM_LIST", rooms.type());
        }
    }

    private static int roomMemberCount(
            TestClient client, long roomId) throws IOException {

        WireMessage response = client.exchange(
                Protocol.request("LIST_ROOMS", new JsonObject())
        );

        assertEquals("ROOM_LIST", response.type());

        for (var element : response.data().getAsJsonArray("rooms")) {
            JsonObject room = element.getAsJsonObject();

            if (room.get("roomId").getAsLong() == roomId) {
                return room.get("memberCount").getAsInt();
            }
        }

        return fail("Không tìm thấy phòng cần kiểm tra");
    }

    private static void assertError(
            WireMessage response, String expectedCode) {

        assertEquals("ERROR", response.type());

        assertEquals(expectedCode,
                response.data().get("code").getAsString());
    }

    private static class TestClient implements AutoCloseable {

        private final Socket socket;
        private final BufferedReader reader;
        private final BufferedWriter writer;

        TestClient(int port) throws IOException {
            socket = new Socket("127.0.0.1", port);
            socket.setSoTimeout(5000);

            reader = new BufferedReader(
                    new InputStreamReader(
                            socket.getInputStream(),
                            StandardCharsets.UTF_8
                    )
            );

            writer = new BufferedWriter(
                    new OutputStreamWriter(
                            socket.getOutputStream(),
                            StandardCharsets.UTF_8
                    )
            );
        }

        WireMessage login(String nickname) throws IOException {
            JsonObject data = new JsonObject();
            data.addProperty("nickname", nickname);

            return exchange(Protocol.request("LOGIN", data));
        }

        WireMessage exchange(WireMessage request)
                throws IOException {

            sendRaw(Protocol.encode(request));

            WireMessage response = receive();

            assertEquals(request.requestId(),
                    response.requestId());

            return response;
        }

        void sendRaw(String line) throws IOException {
            writer.write(line);
            writer.write("\n");
            writer.flush();
        }

        WireMessage receive() throws IOException {
            String line = reader.readLine();

            assertNotNull(line,
                    "Server đóng kết nối trước khi phản hồi");

            return Protocol.decode(line);
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
    }
}