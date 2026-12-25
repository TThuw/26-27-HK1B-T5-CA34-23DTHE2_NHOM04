package vn.edu.hutech.groupchat.client;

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
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.swing.JButton;
import javax.swing.JList;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import com.google.gson.JsonParser;
import vn.edu.hutech.groupchat.client.chat.ChatFrame;
import vn.edu.hutech.groupchat.common.Protocol;
import vn.edu.hutech.groupchat.common.WireMessage;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** Integration of the merged AT02 controller with HH02, using a loopback mock server. */
class Hh02JoinIntegrationTest {

    @Test void joinOkOpensChatAndKeepsSendLockedUntilHistory() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires desktop Swing");
        ClientController controller = new ClientController();
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            server.setSoTimeout(8000);
            FutureTask<Void> mock = new FutureTask<>(() -> {
                try (Socket socket = server.accept();
                     BufferedReader reader = new BufferedReader(new InputStreamReader(
                             socket.getInputStream(), StandardCharsets.UTF_8));
                     PrintWriter writer = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8)) {
                    socket.setSoTimeout(8000);
                    reply(reader, writer, "LOGIN", "LOGIN_OK", "{\"nickname\":\"Huy\"}");
                    reply(reader, writer, "LIST_ROOMS", "ROOM_LIST",
                          "{\"rooms\":[{\"roomId\":1,\"roomName\":\"Integration-HH02\",\"memberCount\":1}]}");
                    reply(reader, writer, "JOIN_ROOM", "JOIN_OK",
                          "{\"roomId\":1,\"roomName\":\"Integration-HH02\",\"members\":[\"Huy\",\"Alice\"]}");
                    // Leave HISTORY pending on purpose, without pretending AT03 is available.
                    assertNull(reader.readLine(), "Only one socket, closed during cleanup");
                }
                return null;
            });
            Thread serverThread = new Thread(mock, "hh02-mock-server");
            serverThread.setDaemon(true);
            serverThread.start();

            try {
                SwingUtilities.invokeAndWait(() -> {
                    controller.start();
                    controller.connectAndLogin("127.0.0.1", server.getLocalPort(), "Huy");
                });
                assertTrue(waitFor(() -> {
                    for (Frame window : Frame.getFrames()) {
                        if (window instanceof RoomListFrame && window.isShowing()) {
                            JList<?> list = firstList(window);
                            if (list != null && list.getModel().getSize() == 1) return true;
                        }
                    }
                    return false;
                }), "Lobby received room list");
                SwingUtilities.invokeAndWait(() -> controller.joinRoom(1));
                assertTrue(waitFor(() -> {
                    for (Frame window : Frame.getFrames()) {
                        if (window instanceof ChatFrame && window.isShowing()
                                && window.getTitle().contains("Integration-HH02")) return true;
                    }
                    return false;
                }), "JOIN_OK opens ChatFrame");
                SwingUtilities.invokeAndWait(() -> {
                    ChatFrame frame = null;
                    for (Frame window : Frame.getFrames()) {
                        if (window instanceof ChatFrame candidate && window.isShowing()
                                && window.getTitle().contains("Integration-HH02")) frame = candidate;
                    }
                    assertNotNull(frame);
                    JButton send = (JButton)find(frame, "sendChat");
                    assertNotNull(send);
                    assertFalse(send.isEnabled(), "Send stays locked until HISTORY.done");
                    JList<?> members = firstList(frame);
                    assertNotNull(members);
                    assertEquals(2, members.getModel().getSize());
                    assertEquals("Huy", members.getModel().getElementAt(0));
                });
            } finally {
                SwingUtilities.invokeAndWait(controller::shutdown);
            }
            mock.get(8, TimeUnit.SECONDS);
        }
    }

    @Test void multipleHistoryBatchesMergeWithLiveAndKeepCorrectRoom() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires desktop Swing");
        ClientController controller = new ClientController();
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            server.setSoTimeout(8000);
            FutureTask<Void> mock = new FutureTask<>(() -> {
                try (Socket socket = server.accept();
                     BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                     PrintWriter writer = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8)) {
                    socket.setSoTimeout(8000);
                    reply(reader, writer, "LOGIN", "LOGIN_OK", "{\"nickname\":\"Huy\"}");
                    reply(reader, writer, "LIST_ROOMS", "ROOM_LIST",
                            "{\"rooms\":[{\"roomId\":1,\"roomName\":\"Integration-HH03\",\"memberCount\":0}]}");
                    WireMessage join = Protocol.decode(reader.readLine());
                    assertEquals("JOIN_ROOM", join.type());
                    writer.println(Protocol.encode(Protocol.response("JOIN_OK", join.requestId(),
                            JsonParser.parseString("{\"roomId\":1,\"roomName\":\"Integration-HH03\",\"members\":[\"Huy\"]}").getAsJsonObject())));
                    var batch0 = historyBatch(0, false, 1, 100);
                    writer.println(Protocol.encode(Protocol.response("HISTORY", join.requestId(), batch0)));
                    writer.println(Protocol.encode(Protocol.response("HISTORY", join.requestId(), batch0)));
                    writer.println(Protocol.encode(Protocol.event("NEW_MESSAGE", chatData(106, 1))));
                    writer.println(Protocol.encode(Protocol.event("NEW_MESSAGE", chatData(50, 1))));
                    writer.println(Protocol.encode(Protocol.event("NEW_MESSAGE", chatData(999, 2))));
                    writer.println(Protocol.encode(Protocol.response("HISTORY", join.requestId(), historyBatch(1, true, 101, 105))));
                    assertNull(reader.readLine());
                }
                return null;
            });
            Thread thread = new Thread(mock, "hh03-history-mock");
            thread.setDaemon(true);
            thread.start();
            try {
                SwingUtilities.invokeAndWait(() -> {
                    controller.start();
                    controller.connectAndLogin("127.0.0.1", server.getLocalPort(), "Huy");
                });
                assertTrue(waitFor(() -> {
                    for (Frame window : Frame.getFrames()) {
                        if (window instanceof RoomListFrame && window.isShowing()) {
                            JList<?> list = firstList(window);
                            if (list != null && list.getModel().getSize() == 1) return true;
                        }
                    }
                    return false;
                }));
                SwingUtilities.invokeAndWait(() -> controller.joinRoom(1));
                assertTrue(waitFor(() -> {
                    for (Frame window : Frame.getFrames()) {
                        if (window instanceof ChatFrame && window.isShowing() && window.getTitle().contains("Integration-HH03")) {
                            return ((JButton)find(window, "sendChat")).isEnabled();
                        }
                    }
                    return false;
                }), "Send enabled after final batch");
                SwingUtilities.invokeAndWait(() -> {
                    ChatFrame frame = null;
                    for (Frame window : Frame.getFrames()) {
                        if (window instanceof ChatFrame candidate && window.isShowing() && window.getTitle().contains("Integration-HH03")) frame = candidate;
                    }
                    assertNotNull(frame);
                    String actual = ((javax.swing.JTextArea)find(frame, "chatTranscript")).getText();
                    var lines = actual.lines().toList();
                    assertEquals(106, lines.size());
                    for (int i = 1; i <= 106; i++) {
                        assertTrue(lines.get(i - 1).endsWith("Tin tiếng Việt #" + i + ";"));
                    }
                    assertFalse(actual.contains("#999;"));
                });
            } finally {
                SwingUtilities.invokeAndWait(controller::shutdown);
            }
            mock.get(8, TimeUnit.SECONDS);
        }
    }

    private static com.google.gson.JsonObject chatData(long id, long room) {
        var message = new vn.edu.hutech.groupchat.common.ChatMessage(id, room,
                "Huy", "Tin tiếng Việt #" + id + ";", "2026-12-25T03:00:00Z");
        return Protocol.GSON.toJsonTree(message).getAsJsonObject();
    }

    private static com.google.gson.JsonObject historyBatch(int index, boolean done, int from, int to) {
        var batch = new com.google.gson.JsonObject();
        batch.addProperty("roomId", 1);
        batch.addProperty("batchIndex", index);
        batch.addProperty("done", done);
        var messages = new com.google.gson.JsonArray();
        for (int id = from; id <= to; id++) messages.add(chatData(id, 1));
        batch.add("messages", messages);
        return batch;
    }

    private static void reply(BufferedReader reader, PrintWriter writer,
            String requestType, String responseType, String data) throws Exception {
        String line = reader.readLine();
        assertNotNull(line, "Expected " + requestType);
        WireMessage request = Protocol.decode(line);
        assertEquals(requestType, request.type());
        assertNotNull(request.requestId());
        writer.println(Protocol.encode(Protocol.response(responseType, request.requestId(),
                JsonParser.parseString(data).getAsJsonObject())));
    }

    private static boolean waitFor(Supplier<Boolean> check) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(7);
        while (System.nanoTime() < deadline) {
            FutureTask<Boolean> task = new FutureTask<>(check::get);
            SwingUtilities.invokeAndWait(task);
            if (task.get()) return true;
            Thread.sleep(25);
        }
        return false;
    }

    private static Component find(Component component, String name) {
        if (name.equals(component.getName())) return component;
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                Component result = find(child, name);
                if (result != null) return result;
            }
        }
        return null;
    }

    private static JList<?> firstList(Component component) {
        if (component instanceof JList<?> list) return list;
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                JList<?> result = firstList(child);
                if (result != null) return result;
            }
        }
        return null;
    }
}
