package vn.edu.hutech.groupchat.server.storage;

import java.sql.SQLException;
import java.util.List;
import vn.edu.hutech.groupchat.common.ChatMessage;

public interface MessageRepository {

    ChatMessage saveMessage(long roomId, String sender,
                            String content, String timestamp)
            throws SQLException;

    List<ChatMessage> loadHistory(long roomId) throws SQLException;
}