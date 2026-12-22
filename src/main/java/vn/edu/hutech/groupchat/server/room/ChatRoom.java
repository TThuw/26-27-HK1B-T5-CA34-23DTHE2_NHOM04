package vn.edu.hutech.groupchat.server.room;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import vn.edu.hutech.groupchat.common.RoomInfo;
import vn.edu.hutech.groupchat.server.ClientSession;

// RoomManager holds its lock whenever it accesses a room.
public class ChatRoom {
    private final long roomId;
    private final String roomName;
    private final Map<String, ClientSession> members = new HashMap<>();

    ChatRoom(RoomInfo info) {
        roomId = info.roomId();
        roomName = info.roomName();
        // Online membership is never restored from storage.
    }

    boolean add(ClientSession session) {
        return members.putIfAbsent(session.sessionId(), session) == null;
    }

    boolean remove(ClientSession session) {
        return members.remove(session.sessionId(), session);
    }

    boolean contains(ClientSession session) {
        return members.get(session.sessionId()) == session;
    }

    List<ClientSession> recipients() {
        return List.copyOf(members.values());
    }

    List<String> nicknames() {
        return members.values().stream().map(ClientSession::nickname).sorted().toList();
    }

    RoomInfo snapshot() {
        return new RoomInfo(roomId, roomName, members.size());
    }
}
