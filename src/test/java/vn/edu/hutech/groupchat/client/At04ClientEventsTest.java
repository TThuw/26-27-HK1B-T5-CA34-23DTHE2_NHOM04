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

    private static String batch(int index, boolean done) {
        return "{\"roomId\":1,\"batchIndex\":" + index + ",\"done\":" + done + ",\"messages\":[]}";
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
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(7);
        while (System.nanoTime() < until) {
            FutureTask<Boolean> task = new FutureTask<>(check::get);
            SwingUtilities.invokeAndWait(task);
            if (task.get()) return true;
            Thread.sleep(25);
        }
        return false;
    }
}
