package vn.edu.hutech.groupchat.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import vn.edu.hutech.groupchat.common.Protocol;
import vn.edu.hutech.groupchat.common.WireMessage;
import vn.edu.hutech.groupchat.common.RoomInfo;
import vn.edu.hutech.groupchat.client.chat.ChatFrame;

import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.io.IOException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ClientController {

    private static final int LOGIN_TIMEOUT_MS = 5000;

    // Timeout cho yêu cầu phòng theo góp ý review AT02.
    private static final int ROOM_TIMEOUT_MS = 10000;

    private volatile ChatClient client;

    private LoginFrame loginFrame;
    private RoomListFrame roomListFrame;
    private ChatFrame chatFrame;

    private String nickname;

    private long currentRoomId = -1;
    private long requestedRoomId = -1;

    private Timer loginTimer;
    private Timer roomTimer;

    private final Map<String, String> pending =
            new HashMap<>();

    public ClientController() {
    }

    public void start() {

        if (loginFrame == null) {
            loginFrame = new LoginFrame(this);
        }

        loginFrame.setVisible(true);
    }

    public void connectAndLogin(
            String host,
            int port,
            String nickname
    ) {

        if (client != null) {
            return;
        }

        JsonObject data = new JsonObject();
        data.addProperty("nickname", nickname);

        WireMessage request;

        try {

            request = Protocol.request("LOGIN", data);

        } catch (RuntimeException e) {

            loginFrame.setBusy(false);

            loginFrame.showError(
                    "Protocol chưa sẵn sàng: "
                    + e.getMessage()
            );

            return;
        }

        pending.put(request.requestId(), "LOGIN");

        ChatClient candidate = new ChatClient();

        client = candidate;

        loginFrame.setBusy(true);

        Thread worker = new Thread(() -> {

            try {

                if (client != candidate) {
                    return;
                }

                candidate.connect(
                        host,
                        port,
                        message -> SwingUtilities.invokeLater(
                                () -> handleMessage(
                                        candidate, message
                                )
                        ),
                        reason -> SwingUtilities.invokeLater(
                                () -> handleDisconnect(
                                        candidate, reason
                                )
                        )
                );

                if (client != candidate) {
                    candidate.close();
                    return;
                }

                if (!candidate.send(request)) {

                    throw new IOException(
                            "Không thể gửi yêu cầu đăng nhập"
                    );
                }

                SwingUtilities.invokeLater(() ->
                        startLoginTimeout(
                                candidate,
                                request.requestId()
                        )
                );

            } catch (IOException | RuntimeException e) {

                candidate.close();

                SwingUtilities.invokeLater(() ->
                        loginFailed(
                                candidate,
                                "Kết nối thất bại: "
                                + e.getMessage()
                        )
                );
            }

        }, "client-connect");

        worker.setDaemon(true);
        worker.start();
    }

    private void startLoginTimeout(
            ChatClient source,
            String requestId
    ) {

        if (client != source
                || !"LOGIN".equals(pending.get(requestId))) {
            return;
        }

        stopLoginTimeout();

        loginTimer = new Timer(LOGIN_TIMEOUT_MS, e -> {

            if (client == source
                    && "LOGIN".equals(pending.get(requestId))) {

                loginFailed(
                        source,
                        "Server không phản hồi đăng nhập "
                        + "trong thời gian quy định. "
                        + "Vui lòng thử lại."
                );
            }
        });

        loginTimer.setRepeats(false);
        loginTimer.start();
    }

    private void stopLoginTimeout() {

        if (loginTimer != null) {

            loginTimer.stop();
            loginTimer = null;
        }
    }

    // AT02: Bắt đầu timeout cho yêu cầu phòng.
    private void startRoomTimeout(
            ChatClient source,
            String requestId,
            String requestType
    ) {

        stopRoomTimeout();

        roomTimer = new Timer(ROOM_TIMEOUT_MS, e -> {

            // Bỏ qua timer cũ nếu kết nối hoặc request đã thay đổi.
            if (client != source
                    || !requestType.equals(
                            pending.get(requestId))) {
                return;
            }

            stopRoomTimeout();

            pending.remove(requestId);

            requestedRoomId = -1;

            switch (requestType) {

                case "LIST_ROOMS" -> {

                    // LIST_ROOMS không thay đổi trạng thái Server.
                    // Có thể mở lại các nút Lobby an toàn.
                    if (roomListFrame != null) {

                        roomListFrame.setBusy(false);

                        roomListFrame.showError(
                                "Server không phản hồi danh sách phòng. "
                                + "Vui lòng làm mới và thử lại."
                        );
                    }
                }

                case "CREATE_ROOM" -> {

                    // Chưa xác định Server đã tạo phòng hay chưa.
                    // Không tự gửi lại yêu cầu.
                    handleDisconnect(
                            source,
                            "Server không phản hồi yêu cầu tạo phòng. "
                            + "Chưa xác định phòng đã được tạo hay chưa. "
                            + "Vui lòng đăng nhập lại để kiểm tra."
                    );
                }

                case "JOIN_ROOM" -> {

                    // Có thể Server đã đưa Client vào phòng.
                    // Đóng kết nối để đồng bộ lại trạng thái.
                    handleDisconnect(
                            source,
                            "Server không phản hồi yêu cầu tham gia phòng. "
                            + "Vui lòng đăng nhập lại."
                    );
                }

                default -> {
                }
            }
        });

        roomTimer.setRepeats(false);
        roomTimer.start();
    }

    private void stopRoomTimeout() {

        if (roomTimer != null) {

            roomTimer.stop();
            roomTimer = null;
        }
    }

    private boolean isRoomRequest(String type) {

        return "LIST_ROOMS".equals(type)
                || "CREATE_ROOM".equals(type)
                || "JOIN_ROOM".equals(type);
    }

    private void handleMessage(
            ChatClient source,
            WireMessage message
    ) {

        if (client != source) {
            return;
        }

        String requestId = message.requestId();
        String requestType = pending.get(requestId);
        String responseType = message.type();

        boolean loginPending =
                pending.containsValue("LOGIN");

        if (requestId != null && requestType == null) {
            return;
        }

        // Giữ bản sửa theo góp ý reviewer AT01.
        if ("LOGIN".equals(requestType)
                && !"LOGIN_OK".equals(responseType)
                && !"ERROR".equals(responseType)) {

            return;
        }

        try {

            if ("ERROR".equals(responseType)) {

                handleError(
                        source,
                        message,
                        requestType,
                        loginPending
                );

                return;
            }

            if (requestType == null) {
                return;
            }

            String expectedResponse = switch (requestType) {

                case "LOGIN" -> "LOGIN_OK";

                case "LIST_ROOMS" -> "ROOM_LIST";

                case "CREATE_ROOM" -> "CREATE_OK";

                case "JOIN_ROOM" -> "JOIN_OK";

                default -> "";
            };

            if (!expectedResponse.equals(responseType)) {

                handleDisconnect(
                        source,
                        "Server trả về phản hồi không hợp lệ"
                );

                return;
            }

            // Hủy timer khi nhận đúng phản hồi của yêu cầu phòng.
            if (isRoomRequest(requestType)) {

                stopRoomTimeout();
            }

            pending.remove(requestId);

            switch (responseType) {

                case "LOGIN_OK" -> {

                    stopLoginTimeout();

                    nickname = message.data()
                            .get("nickname")
                            .getAsString();

                    loginFrame.dispose();
                    loginFrame = null;

                    showLobby();
                }

                case "ROOM_LIST" -> {

                    handleRoomList(message.data());
                }

                case "CREATE_OK" -> {

                    parseRoomInfo(message.data());

                    roomListFrame.setBusy(false);

                    // Làm mới danh sách sau khi tạo phòng.
                    refreshRooms();
                }

                case "JOIN_OK" -> {

                    openChat(message.data());
                }

                default -> {
                }
            }

        } catch (RuntimeException e) {

            handleDisconnect(
                    source,
                    "Không thể xử lý phản hồi: "
                    + e.getMessage()
            );
        }
    }

    private void handleError(
            ChatClient source,
            WireMessage message,
            String requestType,
            boolean loginPending
    ) {

        String error = "Server trả về lỗi";

        JsonElement detail =
                message.data().get("message");

        if (detail != null
                && !detail.isJsonNull()
                && detail.isJsonPrimitive()) {

            error = detail.getAsString();
        }

        if ("LOGIN".equals(requestType)
                || (message.requestId() == null
                && loginPending)) {

            loginFailed(source, error);

            return;
        }

        // ERROR kết thúc yêu cầu phòng đang chờ.
        if (isRoomRequest(requestType)
                || message.requestId() == null) {

            stopRoomTimeout();
        }

        if (message.requestId() != null) {

            pending.remove(message.requestId());

        } else {

            pending.clear();
        }

        requestedRoomId = -1;

        if (roomListFrame != null
                && currentRoomId == -1) {

            roomListFrame.setBusy(false);
        }

        showError(error);
    }

    private RoomInfo parseRoomInfo(JsonObject data) {

        long roomId =
                data.get("roomId").getAsLong();

        String roomName =
                data.get("roomName").getAsString();

        int memberCount =
                data.get("memberCount").getAsInt();

        if (roomId <= 0
                || roomName.isBlank()
                || memberCount < 0) {

            throw new IllegalArgumentException(
                    "Dữ liệu phòng không hợp lệ"
            );
        }

        return new RoomInfo(
                roomId, roomName, memberCount
        );
    }

    private void handleRoomList(JsonObject data) {

        List<RoomInfo> rooms = new ArrayList<>();

        for (JsonElement element
                : data.getAsJsonArray("rooms")) {

            rooms.add(
                    parseRoomInfo(
                            element.getAsJsonObject()
                    )
            );
        }

        if (roomListFrame != null
                && currentRoomId == -1) {

            roomListFrame.setRooms(rooms);
            roomListFrame.setBusy(false);
        }
    }

    private void showLobby() {

        roomListFrame = new RoomListFrame(
                this, nickname
        );

        roomListFrame.setVisible(true);

        refreshRooms();
    }

    private void openChat(JsonObject data) {

        long roomId = data.get("roomId").getAsLong();

        String roomName =
                data.get("roomName").getAsString();

        if (roomId <= 0
                || roomId != requestedRoomId
                || roomName.isBlank()) {

            throw new IllegalArgumentException(
                    "Phản hồi JOIN_OK không hợp lệ"
            );
        }

        List<String> members = new ArrayList<>();

        for (JsonElement member
                : data.getAsJsonArray("members")) {

            members.add(member.getAsString());
        }

        currentRoomId = roomId;

        requestedRoomId = -1;

        ChatFrame candidate = null;

        try {

            candidate = new ChatFrame(
                    this,
                    roomId,
                    roomName,
                    nickname
            );

            candidate.replaceMembers(members);

            candidate.setInputEnabled(false);

        } catch (UnsupportedOperationException e) {

            if (candidate != null) {
                candidate.dispose();
            }

            roomListFrame.showJoinedRoom(
                    roomName, members
            );

            return;
        }

        chatFrame = candidate;

        roomListFrame.dispose();
        roomListFrame = null;

        chatFrame.setVisible(true);
    }

    // Trả về requestId nếu gửi thành công.
    private String sendRequest(
            String type,
            JsonObject data
    ) {

        if (client == null || !client.isConnected()) {

            showError("Client chưa kết nối Server");

            return null;
        }

        WireMessage request =
                Protocol.request(type, data);

        pending.put(request.requestId(), type);

        if (!client.send(request)) {

            pending.remove(request.requestId());

            showError("Không thể gửi yêu cầu");

            return null;
        }

        return request.requestId();
    }

    private boolean sendLobbyRequest(
            String type,
            JsonObject data
    ) {

        if (roomListFrame == null
                || currentRoomId != -1
                || !pending.isEmpty()
                || nickname == null) {

            return false;
        }

        String requestId = sendRequest(type, data);

        if (requestId == null) {

            return false;
        }

        roomListFrame.setBusy(true);

        // Chờ phản hồi tối đa 10 giây.
        startRoomTimeout(
                client,
                requestId,
                type
        );

        return true;
    }

    public void refreshRooms() {

        sendLobbyRequest(
                "LIST_ROOMS", new JsonObject()
        );
    }

    public void createRoom(String roomName) {

        if (roomName == null) {
            return;
        }

        String name = roomName.trim();

        if (name.isEmpty()
                || name.length() > 50
                || name.chars().anyMatch(
                        Character::isISOControl
                )) {

            showError(
                    "Tên phòng phải từ 1 đến 50 ký tự hợp lệ."
            );

            return;
        }

        JsonObject data = new JsonObject();

        data.addProperty("roomName", name);

        sendLobbyRequest("CREATE_ROOM", data);
    }

    public void joinRoom(long roomId) {

        if (roomId <= 0) {

            showError("Phòng không hợp lệ.");

            return;
        }

        JsonObject data = new JsonObject();

        data.addProperty("roomId", roomId);

        if (sendLobbyRequest("JOIN_ROOM", data)) {

            requestedRoomId = roomId;
        }
    }

    private void loginFailed(
            ChatClient source,
            String message
    ) {

        if (client != source) {
            return;
        }

        closeConnection();

        if (loginFrame == null) {
            start();
        }

        loginFrame.setBusy(false);
        loginFrame.showError(message);
    }

    private void handleDisconnect(
            ChatClient source,
            String reason
    ) {

        if (client != source) {
            return;
        }

        logout();

        loginFrame.setBusy(false);
        loginFrame.showError(reason);
    }

    private void showError(String message) {

        if (chatFrame != null) {

            chatFrame.showError(message);

        } else if (roomListFrame != null) {

            roomListFrame.showError(message);

        } else if (loginFrame != null) {

            loginFrame.showError(message);
        }
    }

    private void closeConnection() {

        // Hủy toàn bộ timer khi đóng kết nối.
        stopLoginTimeout();
        stopRoomTimeout();

        ChatClient oldClient = client;

        client = null;

        pending.clear();

        nickname = null;

        currentRoomId = -1;
        requestedRoomId = -1;

        if (oldClient != null) {

            oldClient.close();
        }
    }

    void shutdown() {

        closeConnection();

        if (loginFrame != null) {

            loginFrame.dispose();
            loginFrame = null;
        }

        if (roomListFrame != null) {

            roomListFrame.dispose();
            roomListFrame = null;
        }

        if (chatFrame != null) {

            chatFrame.dispose();
            chatFrame = null;
        }
    }

    public void logout() {

        shutdown();

        start();
    }

    public void leaveRoom() {

        // Bổ sung trong AT03.
        showError(
                "Chức năng rời phòng sẽ bổ sung trong AT03."
        );
    }

    public void sendChat(String content) {
        // Bổ sung trong AT03.
    }

    public void requestHistory() {
        // Bổ sung trong AT04.
    }

    public void requestMembers() {
        // Bổ sung trong AT04.
    }
}