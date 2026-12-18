package vn.edu.hutech.groupchat.client.chat;

import java.util.List;
import javax.swing.JFrame;
import vn.edu.hutech.groupchat.client.ClientController;
import vn.edu.hutech.groupchat.common.ChatMessage;

public class ChatFrame extends JFrame {

    public ChatFrame(ClientController controller, long roomId,
                     String roomName, String nickname) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    public void beginHistory() {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    public void appendMessage(ChatMessage message) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    public void replaceMembers(List<String> members) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    public void appendSystemEvent(String event, String nickname) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    public void showError(String message) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    public void setInputEnabled(boolean enabled) {
        throw new UnsupportedOperationException("Not implemented yet");
    }
}
