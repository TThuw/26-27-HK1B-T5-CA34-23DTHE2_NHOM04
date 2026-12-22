package vn.edu.hutech.groupchat.client.chat;

import java.time.Instant;
import java.util.List;
import javax.swing.*;
import vn.edu.hutech.groupchat.client.ClientController;
import vn.edu.hutech.groupchat.common.ChatMessage;

/** Manual HH02 preview only; no TCP connection or live server. */
public final class ChatUiDemo {

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            MockController mock = new MockController();
            ChatFrame frame = new ChatFrame(mock, 1, "Java - MOCK HH02", "Huy");
            mock.frame = frame;
            frame.replaceMembers(List.of("Huy", "Alice"));
            frame.setVisible(true);
            mock.requestHistory();
        });
    }

    private static final class MockController extends ClientController {
        ChatFrame frame;
        long nextId = 100;

        @Override public void requestHistory() {
            frame.beginHistory();
            Timer timer = new Timer(3000, event -> {
                frame.appendMessage(new ChatMessage(1, 1, "Alice",
                        "Lịch sử mẫu từ controller giả lập.", "2026-12-22T13:00:00Z"));
                frame.setInputEnabled(true);
            });
            timer.setRepeats(false);
            timer.start();
        }

        @Override public void sendChat(String content) {
            frame.appendMessage(new ChatMessage(nextId++, 1, "Huy", content,
                    Instant.now().toString()));
        }

        @Override public void leaveRoom() {
            frame.dispose();
            JOptionPane.showMessageDialog(null, "Mock LEAVE_OK: đã rời phòng.",
                    "HH02 - Mock Controller", JOptionPane.INFORMATION_MESSAGE);
        }

        @Override public void logout() {
            frame.dispose();
        }
    }
}
