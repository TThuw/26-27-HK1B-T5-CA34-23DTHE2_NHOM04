package vn.edu.hutech.groupchat.client.chat;

import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import vn.edu.hutech.groupchat.common.ChatMessage;
import static org.junit.jupiter.api.Assertions.*;

class Hh05RepeatedChatUiTest {
    @Test void repeatedReloadPreservesExactOrderAndDistinctSameContent() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ChatPanel panel = new ChatPanel();
            List<ChatMessage> expected = new ArrayList<>();
            for (int id = 1; id <= 105; id++) {
                expected.add(new ChatMessage(id, 1, "Huy", "Tin tiếng Việt " + id, "2026-12-26T14:00:00Z"));
            }
            expected.add(new ChatMessage(106, 1, "Huy", "Tin tiếng Việt 105", "2026-12-26T14:00:00Z"));
            JTextArea area = find(panel);
            assertNotNull(area);
            for (int reload = 0; reload < 3; reload++) {
                panel.beginHistory();
                panel.appendMessage(expected.getLast());
                for (int i = 0; i < expected.size() - 1; i++) {
                    panel.appendMessage(expected.get(i));
                    panel.appendMessage(expected.get(i));
                }
                List<String> lines = area.getText().lines().toList();
                assertEquals(expected.size(), lines.size(), "no duplicate IDs");
                for (int i = 0; i < lines.size(); i++)
                    assertTrue(lines.get(i).endsWith(": " + expected.get(i).content()), "order " + i);
                assertEquals(2L, lines.stream().filter(line -> line.endsWith(": Tin tiếng Việt 105")).count(),
                        "identical content with distinct IDs remains twice");
            }
        });
    }
    @Test void roomEventsRemainReadableWithLateHistory() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ChatPanel panel = new ChatPanel();
            panel.appendMessage(new ChatMessage(2, 1, "Huy", "Tin sau", "2026-12-26T14:00:00Z"));
            panel.appendSystemEvent("JOINED", "An");
            panel.appendMessage(new ChatMessage(1, 1, "Huy", "Tin trước", "2026-12-26T14:00:00Z"));
            panel.appendSystemEvent("LEFT", "An");
            panel.appendSystemEvent("DISCONNECTED", "Bình");
            String text = find(panel).getText();
            assertTrue(text.indexOf("Tin trước") < text.indexOf("Tin sau"));
            for (String line : List.of("An đã tham gia phòng.", "An đã rời phòng.", "Bình đã mất kết nối."))
                assertTrue(text.contains(line), line);
        });
    }
    private static JTextArea find(Component c) {
        if (c instanceof JTextArea area && "chatTranscript".equals(area.getName())) return area;
        if (c instanceof Container box) for (Component child : box.getComponents()) {
            JTextArea found = find(child); if (found != null) return found;
        }
        return null;
    }
}
