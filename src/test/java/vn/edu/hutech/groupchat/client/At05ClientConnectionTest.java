package vn.edu.hutech.groupchat.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.awt.Component;
import java.awt.Container;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import vn.edu.hutech.groupchat.common.Protocol;
import vn.edu.hutech.groupchat.common.RoomInfo;
import vn.edu.hutech.groupchat.common.WireMessage;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** AT05: regression checks for failed login and recovery, over actual loopback TCP. */
class At05ClientConnectionTest {

    @Test
    void duplicateNicknameAllowsRetryWithDifferentNickname() throws Exception {
        verifyLoginRecovery(false);
    }

    @Test
    void silentServerLoginTimeoutKeepsEdtResponsiveAndAllowsRetry() throws Exception {
        verifyLoginRecovery(true);
    }

    private void verifyLoginRecovery(boolean timeout) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires desktop Swing");

        ClientController controller = new ClientController();
        CountDownLatch firstLoginReceived = new CountDownLatch(1);
        try (ServerSocket server = new ServerSocket(0, 2,
                InetAddress.getByName("127.0.0.1"))) {
            server.setSoTimeout(15000);

            FutureTask<Void> mock = new FutureTask<>(() -> {
                try (Socket socket = server.accept();
                     BufferedReader reader = reader(socket);
                     PrintWriter out = writer(socket)) {
                    socket.setSoTimeout(15000);
                    WireMessage login = read(reader, "LOGIN");
                    assertEquals("AT05-First", login.data().get("nickname").getAsString());
                    firstLoginReceived.countDown();
                    if (!timeout) {
                        out.println(Protocol.encode(Protocol.error(login.requestId(),
                                "NICKNAME_TAKEN", "Nickname đã được sử dụng")));
                    }
                    // When timeout is true, deliberately send no response.
                    assertNull(reader.readLine(), "Failed login must close its TCP socket");
                }

                try (Socket socket = server.accept();
                     BufferedReader reader = reader(socket);
                     PrintWriter out = writer(socket)) {
                    socket.setSoTimeout(15000);
                    WireMessage retry = read(reader, "LOGIN");
                    assertEquals("AT05-Retry", retry.data().get("nickname").getAsString());
                    JsonObject loginData = new JsonObject();
                    loginData.addProperty("nickname", "AT05-Retry");
                    out.println(Protocol.encode(Protocol.response(
                            "LOGIN_OK", retry.requestId(), loginData)));

                    WireMessage list = read(reader, "LIST_ROOMS");
                    JsonObject room = new JsonObject();
                    room.addProperty("roomId", 1);
                    room.addProperty("roomName", "AT05-Room");
                    room.addProperty("memberCount", 0);
                    JsonArray rooms = new JsonArray();
                    rooms.add(room);
                    JsonObject roomData = new JsonObject();
                    roomData.add("rooms", rooms);
                    out.println(Protocol.encode(Protocol.response(
                            "ROOM_LIST", list.requestId(), roomData)));
                    assertNull(reader.readLine(), "Logout must close the retry socket");
                }
                return null;
            });
            Thread worker = new Thread(mock, "at05-login-mock");
            worker.setDaemon(true);
            worker.start();

            LoginFrame login = null;
            try {
                login = onEdt(() -> {
                    controller.start();
                    LoginFrame frame = visible(LoginFrame.class);
                    assertNotNull(frame);
                    controller.connectAndLogin("127.0.0.1", server.getLocalPort(), "AT05-First");
                    return frame;
                });
                final LoginFrame firstFrame = login;
                assertTrue(firstLoginReceived.await(8, TimeUnit.SECONDS));

                if (timeout) {
                    // This runnable must be processed by the EDT while LOGIN is pending.
                    // A blocked EDT would fail the bounded FutureTask.get in onEdt.
                    assertTrue(onEdt(() -> {
                        JButton connect = firstFrame.getRootPane().getDefaultButton();
                        return firstFrame.isShowing() && !connect.isEnabled()
                                && connect.getText().equals("Đang kết nối...");
                    }), "EDT must remain responsive during pending login");
                }

                String error = timeout ? "Server không phản hồi đăng nhập"
                        : "Nickname đã được sử dụng";
                assertTrue(waitFor(() -> errorDialog(firstFrame, error) != null),
                        "Expected login error: " + error);

                onEdt(() -> {
                    JDialog dialog = errorDialog(firstFrame, error);
                    assertNotNull(dialog);
                    dialog.dispose();
                    assertTrue(firstFrame.getRootPane().getDefaultButton().isEnabled(),
                            "Connect must be re-enabled after login failure");
                    assertNull(visible(RoomListFrame.class), "Failed login must not open lobby");
                    controller.connectAndLogin("127.0.0.1", server.getLocalPort(), "AT05-Retry");
                    return null;
                });

                assertTrue(waitFor(() -> {
                    RoomListFrame lobby = visible(RoomListFrame.class);
                    if (lobby == null || firstFrame.isShowing()) return false;
                    JList<?> list = findList(lobby);
                    return list != null && list.getModel().getSize() == 1
                            && list.getModel().getElementAt(0) instanceof RoomInfo room
                            && room.roomName().equals("AT05-Room");
                }), "Retry must open lobby and load rooms");
                onEdt(() -> {
                    controller.logout();
                    return null;
                });
                assertTrue(waitFor(() -> visible(LoginFrame.class) != null
                        && visible(RoomListFrame.class) == null), "Logout must return to login");
                mock.get(8, TimeUnit.SECONDS);
            } finally {
                LoginFrame frame = login;
                onEdt(() -> {
                    if (frame != null) {
                        for (Window w : frame.getOwnedWindows()) {
                            if (w instanceof JDialog && w.isShowing()) w.dispose();
                        }
                    }
                    controller.shutdown();
                    return null;
                });
            }
        }
    }

    private static BufferedReader reader(Socket socket) throws Exception {
        return new BufferedReader(new InputStreamReader(
                socket.getInputStream(), StandardCharsets.UTF_8));
    }

    private static PrintWriter writer(Socket socket) throws Exception {
        return new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8);
    }

    private static WireMessage read(BufferedReader reader, String type) throws Exception {
        String line = reader.readLine();
        assertNotNull(line, "Expected " + type);
        WireMessage message = Protocol.decode(line);
        assertEquals(type, message.type());
        assertNotNull(message.requestId());
        return message;
    }

    private static <T> T onEdt(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        SwingUtilities.invokeLater(task);
        return task.get(3, TimeUnit.SECONDS);
    }

    private static boolean waitFor(BooleanSupplier check) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        do {
            if (onEdt(check::getAsBoolean)) return true;
            Thread.sleep(30);
        } while (System.nanoTime() < end);
        return false;
    }

    private static <T> T visible(Class<T> type) {
        for (Frame frame : Frame.getFrames()) {
            if (type.isInstance(frame) && frame.isShowing()) return type.cast(frame);
        }
        return null;
    }

    private static JDialog errorDialog(LoginFrame frame, String text) {
        for (Window w : frame.getOwnedWindows()) {
            if (w instanceof JDialog dialog && dialog.isShowing()) {
                JOptionPane pane = findPane(dialog);
                if (pane != null && pane.getMessageType() == JOptionPane.ERROR_MESSAGE
                        && String.valueOf(pane.getMessage()).contains(text)) return dialog;
            }
        }
        return null;
    }

    private static JOptionPane findPane(Component c) {
        if (c instanceof JOptionPane pane) return pane;
        if (c instanceof Container box) {
            for (Component child : box.getComponents()) {
                JOptionPane pane = findPane(child);
                if (pane != null) return pane;
            }
        }
        return null;
    }

    private static JList<?> findList(Component c) {
        if (c instanceof JList<?> list) return list;
        if (c instanceof Container box) {
            for (Component child : box.getComponents()) {
                JList<?> list = findList(child);
                if (list != null) return list;
            }
        }
        return null;
    }
}
