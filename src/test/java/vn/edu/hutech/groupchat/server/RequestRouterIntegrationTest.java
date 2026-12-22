package vn.edu.hutech.groupchat.server;

import com.google.gson.JsonObject;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

import vn.edu.hutech.groupchat.common.Protocol;
import vn.edu.hutech.groupchat.common.WireMessage;
import vn.edu.hutech.groupchat.server.room.RoomManager;
import vn.edu.hutech.groupchat.server.storage.SqliteStore;

class RequestRouterIntegrationTest {

    @TempDir
    Path tempDir;

    private RecordingRoomManager roomManager;
    private RequestRouter router;

    private static final List<String> ROOM_REQUESTS = List.of(
            "LIST_ROOMS",
            "CREATE_ROOM",
            "JOIN_ROOM",
            "LEAVE_ROOM",
            "SEND_MESSAGE",
            "GET_HISTORY",
            "LIST_MEMBERS"
    );

    @BeforeEach
    void setUp() {
        SqliteStore store = new SqliteStore(
                tempDir.resolve("unused.db")
        );

        roomManager = new RecordingRoomManager(store);

        router = new RequestRouter(
                new UserManager(), roomManager
        );
    }

    @Test
    void routesAllRoomRequestsAfterLogin() {
        try (TestSession session = new TestSession(router)) {

            login(session, "Alice");

            assertEquals("LOGIN_OK", session.last().type());

            for (String type : ROOM_REQUESTS) {

                WireMessage request =
                        Protocol.request(type, new JsonObject());

                router.handle(session, request);

                assertSame(request, roomManager.lastRequest);
                assertSame(session, roomManager.lastSession);
            }

            assertEquals(7, roomManager.requestCount);
        }
    }

    @Test
    void rejectsRoomRequestsBeforeLogin() {
        try (TestSession session = new TestSession(router)) {

            for (String type : ROOM_REQUESTS) {

                router.handle(
                        session,
                        Protocol.request(type, new JsonObject())
                );

                assertEquals("ERROR", session.last().type());

                assertEquals(
                        "NOT_LOGGED_IN",
                        session.last().data()
                                .get("code").getAsString()
                );
            }

            assertEquals(0, roomManager.requestCount);
        }
    }

    @Test
    void disconnectCleansRoomAndReleasesNickname() {
        try (TestSession first = new TestSession(router);
             TestSession second = new TestSession(router)) {

            login(first, "Alice");

            assertEquals("LOGIN_OK", first.last().type());

            router.disconnect(first);

            assertSame(first, roomManager.lastDisconnected);
            assertEquals(1, roomManager.disconnectCount);

            login(second, "ALICE");

            assertEquals("LOGIN_OK", second.last().type());
        }
    }

    @Test
    void cleanupFailureDoesNotKeepNickname() {
        try (TestSession first = new TestSession(router);
             TestSession second = new TestSession(router)) {

            login(first, "Alice");

            assertEquals("LOGIN_OK", first.last().type());

            roomManager.failDisconnect = true;

            assertDoesNotThrow(() -> router.disconnect(first));

            login(second, "Alice");

            assertEquals("LOGIN_OK", second.last().type());
        }
    }

    @Test
    void initializesDatabaseBeforeListening() throws Exception {

        Path dbPath = tempDir.resolve("data/groupchat.db");

        ChatServer server = new ChatServer(0, dbPath);

        try {
            assertTrue(Files.isRegularFile(dbPath));
            assertTrue(server.port() > 0);

            SqliteStore store = new SqliteStore(dbPath);

            assertTrue(store.loadRooms().isEmpty());

        } finally {
            server.close();
        }
    }

    @Test
    void invalidDatabasePathPreventsStartup() throws Exception {

        Path invalidParent = Files.createFile(
                tempDir.resolve("not-directory")
        );

        assertThrows(SQLException.class, () -> {

            ChatServer server = new ChatServer(
                    0,
                    invalidParent.resolve("groupchat.db")
            );

            server.close();
        });
    }

    private void login(TestSession session, String nickname) {

        JsonObject data = new JsonObject();

        data.addProperty("nickname", nickname);

        router.handle(
                session,
                Protocol.request("LOGIN", data)
        );
    }

    private static class RecordingRoomManager extends RoomManager {

        int requestCount;
        int disconnectCount;

        WireMessage lastRequest;

        ClientSession lastSession;
        ClientSession lastDisconnected;

        boolean failDisconnect;

        RecordingRoomManager(SqliteStore store) {
            super(store, store);
        }

        @Override
        public synchronized void handle(
                ClientSession session,
                WireMessage request) {

            requestCount++;

            lastSession = session;
            lastRequest = request;
        }

        @Override
        public synchronized void disconnect(
                ClientSession session) {

            disconnectCount++;

            lastDisconnected = session;

            if (failDisconnect) {
                throw new IllegalStateException(
                        "Simulated cleanup failure"
                );
            }
        }
    }

    private static class TestSession extends ClientHandler
            implements AutoCloseable {

        private final List<WireMessage> responses =
                new ArrayList<>();

        TestSession(RequestRouter router) {
            super(new Socket(), router);
        }

        @Override
        public boolean send(WireMessage message) {
            responses.add(message);
            return true;
        }

        WireMessage last() {
            return responses.get(responses.size() - 1);
        }

        @Override
        public void close() {
            closeConnection();
        }
    }
}