package vn.edu.hutech.groupchat.server;

import vn.edu.hutech.groupchat.common.RoomInfo;
import java.awt.*;
import java.nio.file.Path;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vn.edu.hutech.groupchat.client.ClientController;
import vn.edu.hutech.groupchat.client.LoginFrame;
import vn.edu.hutech.groupchat.client.RoomListFrame;
import vn.edu.hutech.groupchat.client.chat.ChatFrame;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** HH05: actual server stop while an actual Swing client is in a room. */
class Hh05DisconnectUiTest {
    @TempDir Path temp;
    @Test void serverStopReturnsToLoginWithoutStaleChat() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires desktop Swing");
        ClientController controller = new ClientController();
        try (var server = new Hh05HistoryRepeatTest.RunningServer(temp.resolve("disconnect.db"));
             var peer = new Hh05HistoryRepeatTest.Peer(server.port())) {
            peer.login("Peer");
            long roomId = peer.create("HH05-Disconnect");
            SwingUtilities.invokeAndWait(() -> {
                controller.start();
                controller.connectAndLogin("127.0.0.1", server.port(), "Huy");
            });
            assertTrue(waitFor(() ->
                roomReady(visible(RoomListFrame.class), roomId)),
                "Lobby loaded expected room");
            SwingUtilities.invokeAndWait(() -> controller.joinRoom(roomId));
            assertTrue(waitFor(() -> {
                ChatFrame chat = visible(ChatFrame.class);
                JButton send = (JButton) find(chat, "sendChat");
                return send != null && send.isEnabled();
            }), "Room loaded");
            SwingUtilities.invokeAndWait(() -> controller.sendChat("Tin trước khi mất kết nối"));
            assertTrue(waitFor(() -> {
                JTextArea transcript = (JTextArea) find(visible(ChatFrame.class), "chatTranscript");
                return transcript != null && transcript.getText().contains("Tin trước khi mất kết nối");
            }));
            server.close();
            assertTrue(waitFor(() -> visible(ChatFrame.class) == null
                    && visible(RoomListFrame.class) == null && visible(LoginFrame.class) != null
                    && disconnectDialog() != null), "Server shutdown returns to login and displays alert");
            SwingUtilities.invokeAndWait(() -> {
                JOptionPane pane = disconnectDialog();
                assertNotNull(pane);
                assertEquals(JOptionPane.ERROR_MESSAGE, pane.getMessageType());
                SwingUtilities.getWindowAncestor(pane).dispose();
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                for (Window w : Window.getWindows()) if (w instanceof JDialog dialog && dialog.isShowing()
                        && optionPane(dialog) != null) dialog.dispose();
                controller.logout();
                for (Frame w : Frame.getFrames()) if (w instanceof LoginFrame && w.isShowing()) w.dispose();
            });
        }
    }

    private static <T> T visible(Class<T> type) {
        for (Frame f : Frame.getFrames()) if (type.isInstance(f) && f.isShowing()) return type.cast(f);
        return null;
    }
    private static Component find(Component c, String name) {
        if (c == null) return null;
        if (name.equals(c.getName())) return c;
        if (c instanceof Container box) for (Component child : box.getComponents()) {
            Component found = find(child, name);
            if (found != null) return found;
        }
        return null;
    }
    private static JOptionPane optionPane(Component c) {
        if (c instanceof JOptionPane pane) return pane;
        if (c instanceof Container box) for (Component child : box.getComponents()) {
            JOptionPane pane = optionPane(child);
            if (pane != null) return pane;
        }
        return null;
    }
    private static JOptionPane disconnectDialog() {
        for (Window w : Window.getWindows()) if (w instanceof JDialog && w.isShowing()) {
            JOptionPane p = optionPane(w);
            if (p != null && p.getMessage() != null) {
                String message = p.getMessage().toString();
                if (message.contains("kết nối") && message.contains("Server")) return p;
            }
        }
        return null;
    }
    private static boolean waitFor(BooleanSupplier predicate) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        do {
            FutureTask<Boolean> task = new FutureTask<>(predicate::getAsBoolean);
            SwingUtilities.invokeAndWait(task);
            if (task.get()) return true;
            Thread.sleep(25);
        } while (System.nanoTime() < end);
        return false;
    }
    private static boolean roomReady(Component c, long roomId) {
        if (c instanceof JList<?> list && list.isEnabled()) {
            for (int i = 0; i < list.getModel().getSize(); i++) {
                Object item = list.getModel().getElementAt(i);

                if (item instanceof RoomInfo room
                        && room.roomId() == roomId) {
                    return true;
                }
            }
        }

        if (c instanceof Container box) {
            for (Component child : box.getComponents()) {
                if (roomReady(child, roomId)) {
                    return true;
                }
            }
        }

        return false;
    }
}
