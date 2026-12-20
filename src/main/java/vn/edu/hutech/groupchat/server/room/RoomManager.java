package vn.edu.hutech.groupchat.server.room;

import java.sql.SQLException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import vn.edu.hutech.groupchat.common.Protocol;
import vn.edu.hutech.groupchat.common.RoomInfo;
import vn.edu.hutech.groupchat.common.WireMessage;
import vn.edu.hutech.groupchat.server.ClientSession;
import vn.edu.hutech.groupchat.server.storage.MessageRepository;
import vn.edu.hutech.groupchat.server.storage.RoomRepository;

public class RoomManager {
    private final RoomRepository rooms;
    private final MessageRepository messages;
    private final Map<Long, ChatRoom> byId = new LinkedHashMap<>();
    private final Map<String, Long> roomBySession = new HashMap<>();

    public RoomManager(RoomRepository rooms, MessageRepository messages) {
        this.rooms = rooms;
        this.messages = messages;
    }

    public synchronized void initialize() throws SQLException {
        // Load first so a failed read cannot erase the current state.
        Map<Long, ChatRoom> loaded = new LinkedHashMap<>();
        for (RoomInfo info : rooms.loadRooms()) {
            loaded.put(info.roomId(), new ChatRoom(info));
        }
        byId.clear();
        byId.putAll(loaded);
        roomBySession.clear();
    }

    synchronized List<RoomInfo> snapshot() {
        return byId.values().stream().map(ChatRoom::snapshot).toList();
    }

    // Internal state change only. NH02 will load history before this step.
    synchronized boolean attach(ClientSession session, long roomId) {
        ChatRoom room = byId.get(roomId);
        String id = session.sessionId();
        if (room == null || roomBySession.containsKey(id) || !room.add(session)) {
            return false;
        }
        roomBySession.put(id, roomId);
        return true;
    }

    synchronized boolean detach(ClientSession session, long roomId) {
        String id = session.sessionId();
        if (!Long.valueOf(roomId).equals(roomBySession.get(id))) {
            return false;
        }
        if (!byId.get(roomId).remove(session)) {
            return false;
        }
        roomBySession.remove(id);
        return true;
    }

    public synchronized void handle(ClientSession session, WireMessage request) {
        // NH01 covers the model only. Keep the agreed stub until NH02.
        session.send(Protocol.error(request.requestId(), "SERVER_ERROR",
                "Chức năng phòng chat chưa sẵn sàng"));
    }

    public synchronized void disconnect(ClientSession session) {
        Long roomId = roomBySession.get(session.sessionId());
        if (roomId != null) {
            detach(session, roomId);
        }
    }
}
