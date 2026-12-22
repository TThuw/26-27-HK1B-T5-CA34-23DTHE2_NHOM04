package vn.edu.hutech.groupchat.server.room;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.sql.SQLException;
import java.util.Locale;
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
        String id = request.requestId();
        JsonObject data = request.data();
        if (id == null) {
            session.send(Protocol.error(null, "BAD_REQUEST", "Thiếu requestId"));
            return;
        }
        try {
            switch (request.type()) {
                case "LIST_ROOMS" -> {
                    JsonObject result = new JsonObject();
                    result.add("rooms", Protocol.GSON.toJsonTree(snapshot()));
                    session.send(Protocol.response("ROOM_LIST", id, result));
                }
                case "CREATE_ROOM" -> create(session, id, text(data, "roomName"));
                default -> session.send(Protocol.error(id, "BAD_REQUEST", "Lệnh không hợp lệ"));
            }
        } catch (SQLException e) {
            session.send(Protocol.error(id, "STORAGE_ERROR", "Không thể truy cập dữ liệu phòng"));
        }
    }

    private static String text(JsonObject data, String key) {
        JsonElement value = data.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                ? value.getAsString() : null;
    }

    private void create(ClientSession session, String id, String name) throws SQLException {
        if (name == null) {
            session.send(Protocol.error(id, "BAD_REQUEST", "roomName phải là chuỗi"));
            return;
        }
        String trimmed = name.trim();
        if (trimmed.isBlank() || trimmed.length() > 50 || name.chars().anyMatch(Character::isISOControl)) {
            session.send(Protocol.error(id, "INVALID_ROOM_NAME", "Tên phòng không hợp lệ"));
            return;
        }
        String key = trimmed.toLowerCase(Locale.ROOT);
        for (ChatRoom room : byId.values()) {
            if (room.snapshot().roomName().toLowerCase(Locale.ROOT).equals(key)) {
                session.send(Protocol.error(id, "ROOM_NAME_TAKEN", "Tên phòng đã tồn tại"));
                return;
            }
        }
        RoomInfo info = rooms.createRoom(trimmed);
        byId.put(info.roomId(), new ChatRoom(info));
        session.send(Protocol.response("CREATE_OK", id, Protocol.GSON.toJsonTree(info).getAsJsonObject()));
    }

    public synchronized void disconnect(ClientSession session) {
        Long roomId = roomBySession.get(session.sessionId());
        if (roomId != null) {
            detach(session, roomId);
        }
    }
}
