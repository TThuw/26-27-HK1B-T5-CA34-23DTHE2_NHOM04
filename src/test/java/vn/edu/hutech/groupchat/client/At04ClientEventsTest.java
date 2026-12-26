package vn.edu.hutech.groupchat.client;

import com.google.gson.JsonParser;
import java.awt.Component;
import java.awt.Container;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import vn.edu.hutech.groupchat.client.chat.ChatFrame;
import vn.edu.hutech.groupchat.common.Protocol;
import vn.edu.hutech.groupchat.common.WireMessage;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** Loopback test: exercises AT04 with the merged ChatFrame. */
class At04ClientEventsTest {
    @Test
    void eventsReloadErrorAndLogoutUseOneSocket() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires desktop Swing");
        ClientController controller = new ClientController();
        CountDownLatch continueHistory = new CountDownLatch(1);
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            server.setSoTimeout(15000);
            FutureTask<Void> mock = new FutureTask<>(() -> {
                try (Socket socket = server.accept();
                     BufferedReader reader = new BufferedReader(new InputStreamReader(
                             socket.getInputStream(), StandardCharsets.UTF_8));
                     PrintWriter out = new PrintWriter(socket.getOutputStream(), true,
                             StandardCharsets.UTF_8)) {
                    socket.setSoTimeout(15000);
                    response(out, read(reader, "LOGIN"), "LOGIN_OK", "{\"nickname\":\"Thu\"}");
                    response(out, read(reader, "LIST_ROOMS"), "ROOM_LIST",
                            "{\"rooms\":[{\"roomId\":1,\"roomName\":\"AT04-Test\",\"memberCount\":1}]}");
                    WireMessage join = read(reader, "JOIN_ROOM");
                    response(out, join, "JOIN_OK",
                            "{\"roomId\":1,\"roomName\":\"AT04-Test\",\"members\":[\"Thu\"]}");
                    response(out, join, "HISTORY", batch(0, true));
                    event(out, "ROOM_EVENT", "{\"roomId\":1,\"event\":\"JOINED\",\"nickname\":\"Huy\"}");
                    event(out, "MEMBERS", "{\"roomId\":1,\"members\":[\"Thu\",\"Huy\"]}");
                    event(out, "ROOM_EVENT", "{\"roomId\":2,\"event\":\"JOINED\",\"nickname\":\"Other\"}");
                    event(out, "MEMBERS", "{\"roomId\":2,\"members\":[\"Other\"]}");

                    WireMessage members = read(reader, "LIST_MEMBERS");
                    assertEquals(1, members.data().get("roomId").getAsLong());
                    response(out, members, "MEMBERS", "{\"roomId\":1,\"members\":[\"Thu\",\"Huy\",\"Minh\"]}");

                    WireMessage history = read(reader, "GET_HISTORY");
                    assertEquals(1, history.data().get("roomId").getAsLong());
                    response(out, history, "HISTORY", batch(0, false));
                    event(out, "ROOM_EVENT", "{\"roomId\":1,\"event\":\"LEFT\",\"nickname\":\"Huy\"}");
                    event(out, "MEMBERS", "{\"roomId\":1,\"members\":[\"Thu\",\"Minh\"]}");
                    assertTrue(continueHistory.await(10, TimeUnit.SECONDS));
                    response(out, history, "HISTORY", batch(1, true));

                    WireMessage retry = read(reader, "GET_HISTORY");
                    out.println(Protocol.encode(Protocol.error(retry.requestId(),
                            "STORAGE_ERROR", "Lỗi thử nghiệm")));
                    event(out, "ROOM_EVENT", "{\"roomId\":1,\"event\":\"DISCONNECTED\",\"nickname\":\"Minh\"}");
                    event(out, "MEMBERS", "{\"roomId\":1,\"members\":[\"Thu\"]}");

                    assertNull(reader.readLine(), "Logout must close this same TCP connection");
                }
                return null;
            });
            Thread thread = new Thread(mock, "at04-mock");
            thread.setDaemon(true);
            thread.start();
            try {
                SwingUtilities.invokeAndWait(() -> {
                    controller.start();
                    controller.connectAndLogin("127.0.0.1", server.getLocalPort(), "Thu");
                });
                assertTrue(waitFor(() -> {
                    RoomListFrame lobby = visible(RoomListFrame.class);
                    return lobby != null && firstList(lobby) != null
                            && firstList(lobby).getModel().getSize() == 1;
                }));
                SwingUtilities.invokeAndWait(() -> controller.joinRoom(1));
                assertTrue(waitFor(() -> chat() != null && sendButton().isEnabled()
                        && firstList(chat()).getModel().getSize() == 2
                        && transcript().contains("Huy đã tham gia phòng.")));
                SwingUtilities.invokeAndWait(() -> {
                    assertFalse(transcript().contains("Other"));
                    controller.requestMembers();
                });
                assertTrue(waitFor(() -> firstList(chat()).getModel().getSize() == 3));
                SwingUtilities.invokeAndWait(controller::requestHistory);
                assertTrue(waitFor(() -> !sendButton().isEnabled()
                        && firstList(chat()).getModel().getSize() == 2));
                continueHistory.countDown();
                assertTrue(waitFor(() -> sendButton().isEnabled()
                        && transcript().contains("Huy đã rời phòng.")));
                SwingUtilities.invokeAndWait(controller::requestHistory);
                assertTrue(waitFor(() -> sendButton().isEnabled()
                        && ((JLabel) find(chat(), "chatStatus")).getText().contains("Lỗi thử nghiệm")
                        && firstList(chat()).getModel().getSize() == 1
                        && transcript().contains("Minh đã mất kết nối.")));
                SwingUtilities.invokeAndWait(controller::logout);
                assertTrue(waitFor(() -> visible(LoginFrame.class) != null && chat() == null));
                mock.get(8, TimeUnit.SECONDS);
            } finally {
                continueHistory.countDown();
                SwingUtilities.invokeAndWait(controller::shutdown);
            }
        }
    }

    @Test
    void reloadFailureAfterFirstBatchPreservesPreviouslyVisibleMessages() throws Exception {
        verifyIncompleteReloadRecovery(false);
    }

    @Test
    void reloadTimeoutAfterFirstBatchPreservesPreviouslyVisibleMessages() throws Exception {
        verifyIncompleteReloadRecovery(true);
    }

    private void verifyIncompleteReloadRecovery(boolean timeout) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires desktop Swing");
        ClientController controller = new ClientController();
        CountDownLatch firstBatchChecked = new CountDownLatch(1);
        CountDownLatch retryBatchChecked = new CountDownLatch(1);
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            server.setSoTimeout(30000);
            FutureTask<Void> mock = new FutureTask<>(() -> {
                try (Socket socket = server.accept();
                     BufferedReader reader = new BufferedReader(new InputStreamReader(
                             socket.getInputStream(), StandardCharsets.UTF_8));
                     PrintWriter out = new PrintWriter(socket.getOutputStream(), true,
                             StandardCharsets.UTF_8)) {
                    socket.setSoTimeout(30000);
                    response(out, read(reader, "LOGIN"), "LOGIN_OK", "{\"nickname\":\"Thu\"}");
                    response(out, read(reader, "LIST_ROOMS"), "ROOM_LIST",
                            "{\"rooms\":[{\"roomId\":1,\"roomName\":\"AT04-Reload\",\"memberCount\":1}]}");
                    WireMessage join = read(reader, "JOIN_ROOM");
                    response(out, join, "JOIN_OK",
                            "{\"roomId\":1,\"roomName\":\"AT04-Reload\",\"members\":[\"Thu\"]}");

                    String oldA = chatMessage(1, "OLD-A");
                    String oldB = chatMessage(2, "OLD-B");
                    String liveC = chatMessage(3, "LIVE-C");
                    String newD = chatMessage(4, "NEW-D");
                    String newE = chatMessage(5, "NEW-E");
                    response(out, join, "HISTORY", batch(0, true, oldA, oldB));

                    WireMessage broken = read(reader, "GET_HISTORY");
                    assertEquals(1L, broken.data().get("roomId").getAsLong());
                    response(out, broken, "HISTORY",
                            batch(0, false, oldA, chatMessage(90, "PARTIAL-ONLY")));
                    event(out, "NEW_MESSAGE", liveC);
                    event(out, "ROOM_EVENT",
                            "{\"roomId\":1,\"event\":\"JOINED\",\"nickname\":\"Checkpoint\"}");
                    // Snapshot is sent last so the UI knows batch 0 and live events arrived.
                    event(out, "MEMBERS", "{\"roomId\":1,\"members\":[\"Thu\",\"Checkpoint\"]}");
                    assertTrue(firstBatchChecked.await(9, TimeUnit.SECONDS));

                    if (!timeout) {
                        out.println(Protocol.encode(Protocol.error(broken.requestId(),
                                "STORAGE_ERROR", "Lỗi giữa các batch")));
                    }
                    // For timeout, deliberately send no final batch or ERROR.
                    // Wait for Client to recover and manually retry GET_HISTORY.
                    WireMessage retry = read(reader, "GET_HISTORY");
                    assertNotEquals(broken.requestId(), retry.requestId());

                    // A late reply from the failed/timed-out request must be ignored.
                    response(out, broken, "HISTORY",
                            batch(1, true, chatMessage(91, "STALE-BATCH")));
                    response(out, retry, "HISTORY", batch(0, false, oldA, oldB, liveC, newD));
                    event(out, "NEW_MESSAGE", liveC);
                    event(out, "MEMBERS",
                            "{\"roomId\":1,\"members\":[\"Thu\",\"Checkpoint\",\"Retry\"]}");
                    assertTrue(retryBatchChecked.await(9, TimeUnit.SECONDS));
                    response(out, retry, "HISTORY", batch(1, true, newE));

                    assertNull(reader.readLine(), "Logout must close the original connection");
                }
                return null;
            });
            Thread thread = new Thread(mock, "at04-reload-regression");
            thread.setDaemon(true);
            thread.start();

            try {
                SwingUtilities.invokeAndWait(() -> {
                    controller.start();
                    controller.connectAndLogin("127.0.0.1", server.getLocalPort(), "Thu");
                });
                assertTrue(waitFor(() -> {
                    RoomListFrame lobby = visible(RoomListFrame.class);
                    return lobby != null && firstList(lobby) != null
                            && firstList(lobby).getModel().getSize() == 1;
                }));
                SwingUtilities.invokeAndWait(() -> controller.joinRoom(1));
                assertTrue(waitFor(() -> chat() != null && sendButton().isEnabled()
                        && transcript().contains("OLD-A") && transcript().contains("OLD-B")));

                SwingUtilities.invokeAndWait(controller::requestHistory);
                assertTrue(waitFor(() -> chat() != null && !sendButton().isEnabled()
                        && firstList(chat()).getModel().getSize() == 2));
                FutureTask<String> duringIncompleteReload = new FutureTask<>(At04ClientEventsTest::transcript);
                SwingUtilities.invokeAndWait(duringIncompleteReload);
                String duringReload = duringIncompleteReload.get();
                firstBatchChecked.countDown();

                String expectedError = timeout ? "Server không trả đủ lịch sử" : "Lỗi giữa các batch";
                assertTrue(waitFor(() -> chat() != null && sendButton().isEnabled()
                        && ((JLabel) find(chat(), "chatStatus")).getText().contains(expectedError),
                        18));
                SwingUtilities.invokeAndWait(() -> {
                    String text = transcript();
                    assertTrue(text.contains("OLD-A"));
                    assertTrue(text.contains("OLD-B"),
                            "Previously confirmed OLD-B must remain visible after incomplete reload");
                    assertTrue(text.contains("LIVE-C"), "Live message must not be lost");
                    assertTrue(text.contains("Checkpoint đã tham gia phòng."));
                    assertFalse(text.contains("PARTIAL-ONLY"));
                    assertTrue(((JButton) find(chat(), "requestHistory")).isEnabled());
                });
                assertTrue(duringReload.contains("OLD-A"));
                assertTrue(duringReload.contains("OLD-B"),
                        "Previously confirmed OLD-B must remain visible during incomplete reload");
                assertFalse(duringReload.contains("PARTIAL-ONLY"));

                SwingUtilities.invokeAndWait(controller::requestHistory);
                assertTrue(waitFor(() -> chat() != null && !sendButton().isEnabled()
                        && firstList(chat()).getModel().getSize() == 3));
                SwingUtilities.invokeAndWait(() -> {
                    assertTrue(transcript().contains("OLD-B"));
                    assertFalse(transcript().contains("NEW-D"),
                            "Retry must not commit a partial snapshot");
                });
                retryBatchChecked.countDown();
                assertTrue(waitFor(() -> chat() != null && sendButton().isEnabled()
                        && transcript().contains("NEW-E")));
                SwingUtilities.invokeAndWait(() -> {
                    String text = transcript();
                    for (String value : new String[]{"OLD-A", "OLD-B", "LIVE-C", "NEW-D", "NEW-E"}) {
                        assertTrue(text.contains(value), "Missing " + value);
                        assertEquals(text.indexOf(value), text.lastIndexOf(value),
                                "Duplicate " + value);
                    }
                    assertFalse(text.contains("PARTIAL-ONLY"));
                    assertFalse(text.contains("STALE-BATCH"));
                    assertEquals(5L, text.lines().count());
                });
                SwingUtilities.invokeAndWait(controller::logout);
                mock.get(8, TimeUnit.SECONDS);
            } finally {
                firstBatchChecked.countDown();
                retryBatchChecked.countDown();
                SwingUtilities.invokeAndWait(controller::shutdown);
            }
        }
    }

    private static String chatMessage(long id, String content) {
        return "{\"id\":" + id + ",\"roomId\":1,\"sender\":\"Thu\",\"content\":\""
                + content + "\",\"timestamp\":\"2026-12-26T02:00:00Z\"}";
    }

    private static String batch(int index, boolean done, String... messages) {
        return "{\"roomId\":1,\"batchIndex\":" + index + ",\"done\":" + done
                + ",\"messages\":[" + String.join(",", messages) + "]}";
    }

    private static WireMessage read(BufferedReader in, String type) throws Exception {
        String line = in.readLine();
        assertNotNull(line);
        WireMessage request = Protocol.decode(line);
        assertEquals(type, request.type());
        assertNotNull(request.requestId());
        return request;
    }

    private static void response(PrintWriter out, WireMessage req, String type, String json) {
        out.println(Protocol.encode(Protocol.response(type, req.requestId(),
                JsonParser.parseString(json).getAsJsonObject())));
    }

    private static void event(PrintWriter out, String type, String json) {
        out.println(Protocol.encode(Protocol.event(type, JsonParser.parseString(json).getAsJsonObject())));
    }

    private static <T extends Frame> T visible(Class<T> type) {
        for (Frame frame : Frame.getFrames()) {
            if (type.isInstance(frame) && frame.isShowing()) return type.cast(frame);
        }
        return null;
    }

    private static ChatFrame chat() {
        return visible(ChatFrame.class);
    }

    private static JButton sendButton() {
        return (JButton) find(chat(), "sendChat");
    }

    private static String transcript() {
        return ((JTextArea) find(chat(), "chatTranscript")).getText();
    }

    private static Component find(Component root, String name) {
        if (root == null) return null;
        if (name.equals(root.getName())) return root;
        if (root instanceof Container parent) {
            for (Component child : parent.getComponents()) {
                Component result = find(child, name);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static JList<?> firstList(Component root) {
        if (root instanceof JList<?> list) return list;
        if (root instanceof Container parent) {
            for (Component child : parent.getComponents()) {
                JList<?> result = firstList(child);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static boolean waitFor(Supplier<Boolean> check) throws Exception {
        return waitFor(check, 7);
    }

    private static boolean waitFor(Supplier<Boolean> check, int seconds) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (System.nanoTime() < until) {
            FutureTask<Boolean> task = new FutureTask<>(check::get);
            SwingUtilities.invokeAndWait(task);
            if (task.get()) return true;
            Thread.sleep(25);
        }
        return false;
    }
}
