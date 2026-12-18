package vn.edu.hutech.groupchat.server.room;

import java.sql.SQLException;
import vn.edu.hutech.groupchat.common.WireMessage;
import vn.edu.hutech.groupchat.server.ClientSession;
import vn.edu.hutech.groupchat.server.storage.RoomRepository;
import vn.edu.hutech.groupchat.server.storage.MessageRepository;

public class RoomManager {

    private final RoomRepository rooms;
    private final MessageRepository messages;

    public RoomManager(RoomRepository rooms,
                       MessageRepository messages) {
        this.rooms = rooms;
        this.messages = messages;
    }

    public synchronized void initialize() throws SQLException {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    public synchronized void handle(ClientSession session,
                                    WireMessage request) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    public synchronized void disconnect(ClientSession session) {
        throw new UnsupportedOperationException("Not implemented yet");
    }
}
