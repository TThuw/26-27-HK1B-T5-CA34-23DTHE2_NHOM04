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
