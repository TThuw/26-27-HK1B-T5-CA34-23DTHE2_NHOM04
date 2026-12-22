package vn.edu.hutech.groupchat.client.chat;

import java.awt.BorderLayout;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.Set;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import vn.edu.hutech.groupchat.common.ChatMessage;

public class ChatPanel extends JPanel {

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss").withZone(ZoneId.systemDefault());
    private final JTextArea transcript = new JTextArea();
    private final Set<Long> seenIds = new HashSet<>();

    public ChatPanel() {
        super(new BorderLayout());
        transcript.setName("chatTranscript");
        transcript.setEditable(false);
        transcript.setLineWrap(true);
        transcript.setWrapStyleWord(true);
        add(new JScrollPane(transcript), BorderLayout.CENTER);
    }

    void beginHistory() {
        seenIds.clear();
        transcript.setText("");
    }

    void appendMessage(ChatMessage message) {
        if (!seenIds.add(message.id())) return;
        append("[" + displayTime(message.timestamp()) + "] " + message.sender()
                + ": " + message.content());
    }

    void appendSystemEvent(String event, String nickname) {
        String action = switch (event) {
            case "JOINED" -> "đã tham gia phòng.";
            case "LEFT" -> "đã rời phòng.";
            case "DISCONNECTED" -> "đã mất kết nối.";
            default -> null;
        };
        if (action != null) append("[Hệ thống] " + nickname + " " + action);
    }

    private static String displayTime(String timestamp) {
        if (timestamp == null) return "";
        try {
            return TIME.format(Instant.parse(timestamp));
        } catch (DateTimeParseException e) {
            return timestamp;
        }
    }

    private void append(String line) {
        transcript.append(line + System.lineSeparator());
        transcript.setCaretPosition(transcript.getDocument().getLength());
    }
}
