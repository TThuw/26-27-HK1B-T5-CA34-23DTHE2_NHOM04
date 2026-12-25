package vn.edu.hutech.groupchat.server.room;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import vn.edu.hutech.groupchat.common.ChatMessage;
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
                case "JOIN_ROOM", "LEAVE_ROOM", "SEND_MESSAGE", "GET_HISTORY", "LIST_MEMBERS" ->
                        handleRoomRequest(session, request);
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

    private void handleRoomRequest(ClientSession session, WireMessage request) throws SQLException {
        long roomId = roomId(request.data());
        String id = request.requestId();
        if (roomId <= 0) {
            session.send(Protocol.error(id, "BAD_REQUEST", "roomId phải là số nguyên dương"));
            return;
        }
        if ("JOIN_ROOM".equals(request.type())) {
            join(session, id, roomId);
            return;
        }
        ChatRoom room = byId.get(roomId);
        if (room == null || !room.contains(session)) {
            session.send(Protocol.error(id, "NOT_IN_ROOM", "Bạn không ở phòng này"));
            return;
        }
        switch (request.type()) {
            case "LEAVE_ROOM" -> {
                detach(session, roomId);
                JsonObject result = new JsonObject();
                result.addProperty("roomId", roomId);
                session.send(Protocol.response("LEAVE_OK", id, result));
                notifyMembers(room, "LEFT", session);
            }
            case "LIST_MEMBERS" -> session.send(Protocol.response("MEMBERS", id, members(room)));
            case "GET_HISTORY" -> sendHistory(session, id, roomId, messages.loadHistory(roomId));
            case "SEND_MESSAGE" -> {
                String content = text(request.data(), "content");
                if (content == null) {
                    session.send(Protocol.error(id, "BAD_REQUEST", "content phải là chuỗi"));
                } else if (content.isBlank() || content.length() > 1000) {
                    session.send(Protocol.error(id, "INVALID_CONTENT", "Nội dung tin nhắn không hợp lệ"));
                } else {
                    MessageDispatcher.dispatch(messages, room, session, id, content);
                }
            }
        }
    }

    private static long roomId(JsonObject data) {
        JsonElement value = data.get("roomId");
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            return -1;
        }
        try {
            return Long.parseLong(value.getAsString());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static JsonObject members(ChatRoom room) {
        JsonObject data = new JsonObject();
        data.addProperty("roomId", room.snapshot().roomId());
        data.add("members", Protocol.GSON.toJsonTree(room.nicknames()));
        return data;
    }

    private void join(ClientSession session, String id, long roomId) throws SQLException {
        ChatRoom room = byId.get(roomId);
        if (room == null) {
            session.send(Protocol.error(id, "ROOM_NOT_FOUND", "Phòng không tồn tại"));
            return;
        }
        if (roomBySession.containsKey(session.sessionId())) {
            session.send(Protocol.error(id, "ALREADY_IN_ROOM", "Hãy rời phòng hiện tại trước"));
            return;
        }
        // Read before attaching so a storage error leaves the session in the lobby.
        List<ChatMessage> history = messages.loadHistory(roomId);
        if (!attach(session, roomId)) {
            session.send(Protocol.error(id, "ALREADY_IN_ROOM", "Phiên đã ở trong phòng"));
            return;
        }
        JsonObject result = members(room);
        result.addProperty("roomName", room.snapshot().roomName());
        if (!session.send(Protocol.response("JOIN_OK", id, result))
                || !sendHistory(session, id, roomId, history)) {
            // The session closed or its queue filled before the join completed.
            detach(session, roomId);
            return;
        }
        notifyMembers(room, "JOINED", session);
    }

    // RoomManager holds the lock while enqueueing each event and its matching snapshot.
    private static void notifyMembers(ChatRoom room, String event, ClientSession actor) {
        JsonObject data = new JsonObject();
        data.addProperty("roomId", room.snapshot().roomId());
        data.addProperty("event", event);
        data.addProperty("nickname", actor.nickname());
        WireMessage change = Protocol.event("ROOM_EVENT", data);
        WireMessage update = Protocol.event("MEMBERS", members(room));
        for (ClientSession recipient : room.recipients()) {
            if (recipient != actor && recipient.send(change)) {
                recipient.send(update);
            }
        }
    }

    // SqliteStore returns messages ordered by ascending id.
    private static boolean sendHistory(ClientSession session, String id, long roomId,
                                    List<ChatMessage> history) {
        final int batchSize = 100;
        int start = 0;
        do {
            int end = Math.min(start + batchSize, history.size());
            JsonObject batch = new JsonObject();
            batch.addProperty("roomId", roomId);
            batch.addProperty("batchIndex", start / batchSize);
            batch.addProperty("done", end == history.size());
            batch.add("messages", Protocol.GSON.toJsonTree(history.subList(start, end)));
            if (!session.send(Protocol.response("HISTORY", id, batch))) {
                return false;
            }
            start = end;
        } while (start < history.size());
        return true;
    }

    public synchronized void disconnect(ClientSession session) {
        Long roomId = roomBySession.get(session.sessionId());
        if (roomId != null && detach(session, roomId)) {
            notifyMembers(byId.get(roomId), "DISCONNECTED", session);
        }
    }
}
