package vn.edu.hutech.groupchat.server.storage;

import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import vn.edu.hutech.groupchat.common.RoomInfo;
import vn.edu.hutech.groupchat.common.ChatMessage;

public class SqliteStore implements RoomRepository, MessageRepository {

    private final Path dbPath;

    public SqliteStore(Path dbPath) {
        this.dbPath = dbPath;
    }

    public void initialize() throws SQLException {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    @Override
    public List<RoomInfo> loadRooms() throws SQLException {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    @Override
    public RoomInfo createRoom(String roomName) throws SQLException {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    @Override
    public ChatMessage saveMessage(long roomId, String sender,
                                   String content, String timestamp)
            throws SQLException {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    @Override
    public List<ChatMessage> loadHistory(long roomId) throws SQLException {
        throw new UnsupportedOperationException("Not implemented yet");
    }
}
