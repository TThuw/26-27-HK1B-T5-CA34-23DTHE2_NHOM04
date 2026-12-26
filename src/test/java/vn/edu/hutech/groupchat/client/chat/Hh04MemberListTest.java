package vn.edu.hutech.groupchat.client.chat;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.event.WindowEvent;
import java.util.List;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import vn.edu.hutech.groupchat.client.ClientController;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class Hh04MemberListTest {
    private static Component find(Component c, String name) {
        if (name.equals(c.getName())) return c;
        if (c instanceof Container container) {
            for (Component child : container.getComponents()) {
                Component match = find(child, name);
                if (match != null) return match;
            }
        }
        return null;
    }

    @Test void frameShowsAuthoritativeMemberSnapshotsIncludingEmpty() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires desktop Swing");
        SwingUtilities.invokeAndWait(() -> {
            ChatFrame frame = new ChatFrame(new StubController(), 1, "Test", "Huy");
            try {
                MemberListPanel panel = (MemberListPanel) find(frame, "memberListPanel");
                assertNotNull(panel, "MemberListPanel owns the list");
                JList<?> list = (JList<?>) find(panel, "roomMembers");
                JLabel count = (JLabel) find(panel, "memberCount");
                assertNotNull(list);
                assertNotNull(count);
                frame.replaceMembers(List.of("Huy", "Nguyễn Anh Thư"));
                assertEquals(2, list.getModel().getSize());
                assertEquals("Nguyễn Anh Thư", list.getModel().getElementAt(1));
                assertEquals("2 thành viên", count.getText());
                frame.replaceMembers(List.of("Huy", "Minh Thư"));
                assertEquals(2, list.getModel().getSize());
                assertEquals("Minh Thư", list.getModel().getElementAt(1));
                frame.replaceMembers(List.of());
                assertEquals(0, list.getModel().getSize());
                assertEquals("0 thành viên", count.getText());
                frame.replaceMembers(null);
                assertEquals(0, list.getModel().getSize());
            } finally { frame.dispose(); }
        });
    }

    @Test void eventsAreDisplayedWithoutInventingMembership() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires desktop Swing");
        SwingUtilities.invokeAndWait(() -> {
            ChatFrame frame = new ChatFrame(new StubController(), 1, "Test", "Huy");
            try {
                frame.replaceMembers(List.of("Huy"));
                frame.appendSystemEvent("JOINED", "Minh Thư");
                frame.appendSystemEvent("LEFT", "Alice");
                frame.appendSystemEvent("DISCONNECTED", "Bob");
                JTextArea text = (JTextArea) find(frame, "chatTranscript");
                assertTrue(text.getText().contains("Minh Thư đã tham gia phòng."));
                assertTrue(text.getText().contains("Alice đã rời phòng."));
                assertTrue(text.getText().contains("Bob đã mất kết nối."));
                JList<?> members = (JList<?>) find(frame, "roomMembers");
                assertNotNull(members);
                assertEquals(1, members.getModel().getSize(),
                        "Membership changes only when server sends a snapshot");
            } finally { frame.dispose(); }
        });
    }

    @Test void reloadErrorAndWindowCloseUseController() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires desktop Swing");
        SwingUtilities.invokeAndWait(() -> {
            StubController controller = new StubController();
            ChatFrame frame = new ChatFrame(controller, 1, "Test", "Huy");
            try {
                JButton reload = (JButton) find(frame, "requestHistory");
                assertFalse(reload.isEnabled());
                frame.setInputEnabled(true);
                reload.doClick();
                assertEquals(1, controller.reloads);
                frame.showError("Lỗi thử");
                assertEquals("Lỗi: Lỗi thử", ((JLabel) find(frame, "chatStatus")).getText());
                frame.dispatchEvent(new WindowEvent(frame, WindowEvent.WINDOW_CLOSING));
                assertEquals(1, controller.logouts);
                assertEquals(WindowConstants.DO_NOTHING_ON_CLOSE, frame.getDefaultCloseOperation());
            } finally { frame.dispose(); }
        });
    }

    static final class StubController extends ClientController {
        int reloads, logouts;
        @Override public void requestHistory() { reloads++; }
        @Override public void logout() { logouts++; }
    }
}
