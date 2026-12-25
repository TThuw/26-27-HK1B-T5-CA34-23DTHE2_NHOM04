package vn.edu.hutech.groupchat.client.chat;

import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.util.List;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import vn.edu.hutech.groupchat.client.ClientController;
import vn.edu.hutech.groupchat.common.ChatMessage;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class ChatUiTest {

    private static ChatMessage message(long id, long room, String text) {
        return new ChatMessage(id, room, "Alice", text, "2026-12-22T13:00:00Z");
    }

    private static Component find(Component c, String name) {
        if (name.equals(c.getName())) return c;
        if (c instanceof Container container) {
            for (Component child : container.getComponents()) {
                Component found = find(child, name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static String transcript(Component c) {
        return ((JTextArea)find(c, "chatTranscript")).getText();
    }

    @Test void historyDeduplicatesAndResets() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ChatPanel panel = new ChatPanel();
            panel.appendMessage(message(1, 2, "hello"));
            panel.appendMessage(message(1, 2, "duplicate"));
            assertTrue(transcript(panel).contains("Alice: hello"));
            assertFalse(transcript(panel).contains("duplicate"));
            panel.beginHistory();
            assertEquals("", transcript(panel));
            panel.appendMessage(message(1, 2, "loaded again"));
            assertTrue(transcript(panel).contains("loaded again"));
        });
    }

    @Test void systemEventIsDisplayed() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ChatPanel panel = new ChatPanel();
            panel.appendSystemEvent("JOINED", "Bob");
            assertTrue(transcript(panel).contains("Bob"));
        });
    }

    @Test void frameUsesMockControllerAndWaitsForHistory() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires desktop Swing");
        SwingUtilities.invokeAndWait(() -> {
            MockController controller = new MockController();
            ChatFrame frame = new ChatFrame(controller, 2, "Java", "Huy");
            try {
                JButton send = (JButton)find(frame, "sendChat");
                JTextField input = (JTextField)find(frame, "chatInput");
                assertFalse(send.isEnabled());
                frame.replaceMembers(List.of("Huy", "Alice"));
                frame.beginHistory();
                frame.appendMessage(message(1, 2, "history"));
                frame.appendMessage(message(5, 3, "wrong room"));
                assertTrue(transcript(frame).contains("history"));
                assertFalse(transcript(frame).contains("wrong room"));
                assertFalse(send.isEnabled());
                frame.setInputEnabled(true);
                assertTrue(send.isEnabled());
                input.setText(" ");
                send.doClick();
                assertNull(controller.sent);
                input.setText("hello server");
                send.doClick();
                assertEquals("hello server", controller.sent);
                assertFalse(((JLabel)find(frame, "chatStatus")).getText().startsWith("Lỗi:"));
                assertFalse(transcript(frame).contains("hello server"));
                frame.appendMessage(message(2, 2, "hello server"));
                assertTrue(transcript(frame).contains("hello server"));
                ((JButton)find(frame, "leaveRoom")).doClick();
                assertTrue(controller.left);
                frame.beginHistory();
                assertFalse(send.isEnabled());
                frame.setInputEnabled(true); // empty history, done=true
                assertTrue(send.isEnabled());
            } finally {
                frame.dispose();
            }
        });
    }

    @Test void historyAndLiveMessagesStayInIdOrder() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ChatPanel panel = new ChatPanel();
            panel.beginHistory();
            panel.appendMessage(message(3, 2, "Tin thứ ba"));
            panel.appendSystemEvent("JOINED", "Bob");
            panel.appendMessage(message(1, 2, "Tin thứ nhất"));
            panel.appendMessage(message(2, 2, "Tin thứ hai"));
            panel.appendMessage(message(2, 2, "Không được lặp"));
            String actual = transcript(panel);
            assertTrue(actual.indexOf("Tin thứ nhất") < actual.indexOf("Tin thứ hai"));
            assertTrue(actual.indexOf("Tin thứ hai") < actual.indexOf("Tin thứ ba"));
            assertFalse(actual.contains("Không được lặp"));
            assertTrue(actual.contains("Bob"));
        });
    }

    @Test void unicodeSenderContentAndLocalTimeAreAccurate() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ChatPanel panel = new ChatPanel();
            ChatMessage item = new ChatMessage(1, 2, "Nguyễn Hoàng Huy", "Tiếng Việt: xin chào!", "2026-12-22T13:00:00Z");
            panel.appendMessage(item);
            String local = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss")
                    .withZone(java.time.ZoneId.systemDefault()).format(java.time.Instant.parse(item.timestamp()));
            assertEquals("[" + local + "] Nguyễn Hoàng Huy: Tiếng Việt: xin chào!" + System.lineSeparator(), transcript(panel));
        });
    }

    private static final class MockController extends ClientController {
        String sent;
        boolean left;
        @Override public void sendChat(String content) { sent = content; }
        @Override public void leaveRoom() { left = true; }
    }
}
