package vn.edu.hutech.groupchat.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import vn.edu.hutech.groupchat.client.chat.ChatFrame;
import vn.edu.hutech.groupchat.common.ChatMessage;
import vn.edu.hutech.groupchat.common.Protocol;
import vn.edu.hutech.groupchat.common.RoomInfo;
import vn.edu.hutech.groupchat.common.WireMessage;

import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

public class ClientController {

    private static final int LOGIN_TIMEOUT_MS = 5000;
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
    private Timer membersTimer;

    private final Map<String, String> pending = new HashMap<>();

    // AT03: Quản lý lịch sử khi tham gia phòng.
    private String historyRequestId;
    private int nextHistoryBatch;

    // AT04: Chỉ thay lịch sử đang hiển thị khi GET_HISTORY hoàn tất.
    private final List<ChatMessage> pendingReloadHistory = new ArrayList<>();

    // Giữ đúng thứ tự tin nhắn và sự kiện đến trong lúc tải HISTORY.
    private final List<Consumer<ChatFrame>> bufferedChatEvents =
            new ArrayList<>();

    // AT03: Theo dõi timeout của từng yêu cầu gửi tin nhắn.
    private final Map<String, Timer> sendTimers =
            new HashMap<>();

    public ClientController() {
    }

    // Đảm bảo các thao tác giao diện thực hiện trên EDT.
    private boolean deferToEdt(Runnable action) {

        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(action);
            return true;
        }

        return false;
    }

    public void start() {

        if (deferToEdt(this::start)) {
            return;
        }

        if (loginFrame == null) {
            loginFrame = new LoginFrame(this);
        }

        loginFrame.setVisible(true);
    }

    // ==================== AT01: LOGIN ====================

    public void connectAndLogin(
            String host,
            int port,
            String nickname
    ) {

        if (deferToEdt(() ->
                connectAndLogin(host, port, nickname))) {
            return;
        }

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

    // ==================== TIMEOUT ====================

    private void startRoomTimeout(
            ChatClient source,
            String requestId,
            String requestType
    ) {

        stopRoomTimeout();

        roomTimer = new Timer(ROOM_TIMEOUT_MS, e -> {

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

                    if (roomListFrame != null) {

                        roomListFrame.setBusy(false);

                        roomListFrame.showError(
                                "Server không phản hồi danh sách phòng. "
                                + "Vui lòng làm mới và thử lại."
                        );
                    }
                }

                case "CREATE_ROOM" -> handleDisconnect(
                        source,
                        "Server không phản hồi yêu cầu tạo phòng. "
                        + "Chưa xác định phòng đã được tạo hay chưa. "
                        + "Vui lòng đăng nhập lại để kiểm tra."
                );

                case "JOIN_ROOM" -> handleDisconnect(
                        source,
                        "Server không phản hồi yêu cầu tham gia phòng. "
                        + "Vui lòng đăng nhập lại."
                );

                case "JOIN_HISTORY" -> handleDisconnect(
                        source,
                        "Server không gửi đầy đủ lịch sử phòng. "
                        + "Vui lòng đăng nhập lại."
                );

                case "GET_HISTORY" -> {
                    finishHistory();
                    showError("Server không trả đủ lịch sử. "
                            + "Có thể tải lại để nhận đầy đủ tin nhắn.");
                }

                case "LEAVE_ROOM" -> handleDisconnect(
                        source,
                        "Server không phản hồi yêu cầu rời phòng. "
                        + "Vui lòng đăng nhập lại."
                );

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
                || "JOIN_ROOM".equals(type)
                || "JOIN_HISTORY".equals(type)
                || "GET_HISTORY".equals(type)
                || "LEAVE_ROOM".equals(type);
    }

    // LIST_MEMBERS có thể chạy song song với HISTORY hoặc SEND_MESSAGE.
    private void startMembersTimeout(ChatClient source, String requestId) {
        stopMembersTimeout();
        membersTimer = new Timer(ROOM_TIMEOUT_MS, e -> {
            if (client == source
                    && "LIST_MEMBERS".equals(pending.get(requestId))) {
                finishRequest(requestId, "LIST_MEMBERS");
                showError("Server không phản hồi danh sách thành viên.");
            }
        });
        membersTimer.setRepeats(false);
        membersTimer.start();
    }

    private void stopMembersTimeout() {
        if (membersTimer != null) {
            membersTimer.stop();
            membersTimer = null;
        }
    }

    private void clearMembersRequests() {
        stopMembersTimeout();
        pending.entrySet().removeIf(
                entry -> "LIST_MEMBERS".equals(entry.getValue()));
    }

    private void startSendTimeout(
            ChatClient source,
            String requestId
    ) {

        Timer timer = new Timer(ROOM_TIMEOUT_MS, e -> {

            if (client == source
                    && "SEND_MESSAGE".equals(
                            pending.get(requestId))) {

                handleDisconnect(
                        source,
                        "Server không phản hồi yêu cầu gửi tin nhắn. "
                        + "Chưa xác định tin nhắn đã được lưu hay chưa. "
                        + "Vui lòng đăng nhập lại để kiểm tra."
                );
            }
        });

        timer.setRepeats(false);

        sendTimers.put(requestId, timer);
        timer.start();
    }

    private void stopSendTimeout(String requestId) {

        Timer timer = sendTimers.remove(requestId);

        if (timer != null) {
            timer.stop();
        }
    }

    private void clearSendRequests() {

        for (Timer timer : sendTimers.values()) {
            timer.stop();
        }

        sendTimers.clear();

        pending.entrySet().removeIf(
                entry -> "SEND_MESSAGE".equals(entry.getValue())
        );
    }

    private void finishRequest(
            String requestId,
            String requestType
    ) {

        pending.remove(requestId);

        if (isRoomRequest(requestType)) {
            stopRoomTimeout();
        }

        if ("SEND_MESSAGE".equals(requestType)) {
            stopSendTimeout(requestId);
        }

        if ("LIST_MEMBERS".equals(requestType)) {
            stopMembersTimeout();
        }
    }

    // ==================== ĐIỀU PHỐI PHẢN HỒI ====================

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

        // Bỏ qua phản hồi cũ hoặc requestId không còn hiệu lực.
        if (requestId != null && requestType == null) {
            return;
        }

        // Giữ bản sửa lỗi theo review AT01.
        if ("LOGIN".equals(requestType)
                && !"LOGIN_OK".equals(responseType)
                && !"ERROR".equals(responseType)) {
            return;
        }

        try {

            if ("ERROR".equals(responseType)) {

                handleError(source, message, requestType);
                return;
            }

            // NEW_MESSAGE có thể là phản hồi hoặc sự kiện.
            if ("NEW_MESSAGE".equals(responseType)
                    && (requestId == null
                    || "SEND_MESSAGE".equals(requestType))) {

                handleNewMessage(message);
                return;
            }

            // MEMBERS có thể là snapshot chủ động hoặc phản hồi LIST_MEMBERS.
            if ("MEMBERS".equals(responseType)
                    && (requestId == null || "LIST_MEMBERS".equals(requestType))) {
                handleMembers(message);
                return;
            }

            // ROOM_EVENT chỉ là sự kiện chủ động, không có requestId.
            if ("ROOM_EVENT".equals(responseType) && requestId == null) {
                handleRoomEvent(message.data());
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

                case "JOIN_HISTORY", "GET_HISTORY" -> "HISTORY";

                case "LIST_MEMBERS" -> "MEMBERS";

                case "SEND_MESSAGE" -> "NEW_MESSAGE";

                case "LEAVE_ROOM" -> "LEAVE_OK";

                default -> "";
            };

            if (!expectedResponse.equals(responseType)) {

                handleDisconnect(
                        source,
                        "Server trả về phản hồi không hợp lệ"
                );

                return;
            }

            // HISTORY có thể gồm nhiều batch.
            // Không xóa requestId trước khi done=true.
            if ("HISTORY".equals(responseType)) {

                handleHistory(
                        source,
                        requestId,
                        requestType,
                        message.data()
                );

                return;
            }

            finishRequest(requestId, requestType);

            switch (responseType) {

                case "LOGIN_OK" -> {

                    stopLoginTimeout();

                    nickname = message.data()
                            .get("nickname").getAsString();

                    loginFrame.dispose();
                    loginFrame = null;

                    showLobby();
                }

                case "ROOM_LIST" ->
                        handleRoomList(message.data());

                case "CREATE_OK" -> {

                    parseRoomInfo(message.data());

                    roomListFrame.setBusy(false);

                    refreshRooms();
                }

                case "JOIN_OK" -> {

                    openChat(message.data());

                    // JOIN_OK và HISTORY dùng chung requestId.
                    historyRequestId = requestId;
                    nextHistoryBatch = 0;

                    pendingReloadHistory.clear();
                    bufferedChatEvents.clear();

                    pending.put(
                            requestId,
                            "JOIN_HISTORY"
                    );

                    startRoomTimeout(
                            source,
                            requestId,
                            "JOIN_HISTORY"
                    );
                }

                case "LEAVE_OK" ->
                        handleLeaveOk(message.data());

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
            String requestType
    ) {

        String error = "Server trả về lỗi";

        JsonElement detail = message.data().get("message");

        if (detail != null
                && !detail.isJsonNull()
                && detail.isJsonPrimitive()) {

            error = detail.getAsString();
        }

        boolean loginPending =
                pending.containsValue("LOGIN");

        if ("LOGIN".equals(requestType)
                || (message.requestId() == null
                && loginPending)) {

            loginFailed(source, error);
            return;
        }

        // Không xác định được yêu cầu thay đổi trạng thái
        // nào đã thất bại khi requestId bị null.
        if (message.requestId() == null) {

            if (pending.containsValue("CREATE_ROOM")
                    || pending.containsValue("JOIN_ROOM")
                    || pending.containsValue("JOIN_HISTORY")
                    || pending.containsValue("LEAVE_ROOM")
                    || pending.containsValue("SEND_MESSAGE")) {

                handleDisconnect(
                        source,
                        error + ". Vui lòng đăng nhập lại."
                );

                return;
            }

            boolean reloadingHistory = pending.containsValue("GET_HISTORY");
            stopRoomTimeout();
            clearMembersRequests();
            pending.clear();
            if (reloadingHistory) {
                finishHistory();
            }

        } else {

            finishRequest(
                    message.requestId(),
                    requestType
            );
        }

        if ("JOIN_HISTORY".equals(requestType)) {

            handleDisconnect(
                    source,
                    error + ". Không thể tải đầy đủ lịch sử. "
                    + "Vui lòng đăng nhập lại."
            );

            return;
        }

        if ("GET_HISTORY".equals(requestType)) {
            finishHistory();
        }

        requestedRoomId = -1;

        if (roomListFrame != null
                && currentRoomId == -1) {

            roomListFrame.setBusy(false);
        }

        // LEAVE_ROOM thất bại: vẫn ở phòng cũ.
        if ("LEAVE_ROOM".equals(requestType)
                && chatFrame != null
                && historyRequestId == null) {

            chatFrame.setInputEnabled(true);
        }

        showError(error);
    }

    // ==================== AT02: LOBBY ====================

    private RoomInfo parseRoomInfo(JsonObject data) {

        long roomId = data.get("roomId").getAsLong();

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
                roomId,
                roomName,
                memberCount
        );
    }

    private void handleRoomList(JsonObject data) {

        List<RoomInfo> rooms = new ArrayList<>();

        for (JsonElement element
                : data.getAsJsonArray("rooms")) {

            rooms.add(
                    parseRoomInfo(element.getAsJsonObject())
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
                this,
                nickname
        );

        roomListFrame.setVisible(true);

        refreshRooms();
    }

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

        startRoomTimeout(
                client,
                requestId,
                type
        );

        return true;
    }

    public void refreshRooms() {

        if (deferToEdt(this::refreshRooms)) {
            return;
        }

        sendLobbyRequest(
                "LIST_ROOMS",
                new JsonObject()
        );
    }

    public void createRoom(String roomName) {

        if (deferToEdt(() -> createRoom(roomName))) {
            return;
        }

        if (roomName == null) {
            return;
        }

        String name = roomName.trim();

        if (name.isEmpty()
                || name.length() > 50
                || name.chars().anyMatch(
                        Character::isISOControl)) {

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

        if (deferToEdt(() -> joinRoom(roomId))) {
            return;
        }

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

    // ==================== AT03: CHATFRAME ====================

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

            // Chỉ cho gửi sau khi HISTORY hoàn tất.
            candidate.setInputEnabled(false);

        } catch (UnsupportedOperationException e) {

            // Tương thích khi HH02 chưa được merge.
            if (candidate != null) {
                candidate.dispose();
            }

            roomListFrame.showJoinedRoom(
                    roomName,
                    members
            );

            return;
        }

        chatFrame = candidate;

        roomListFrame.dispose();
        roomListFrame = null;

        chatFrame.setVisible(true);
    }

    private ChatMessage parseChatMessage(JsonObject data) {

        ChatMessage message = Protocol.GSON.fromJson(
                data,
                ChatMessage.class
        );

        if (message == null
                || message.id() <= 0
                || message.roomId() <= 0
                || message.sender() == null
                || message.sender().isBlank()
                || message.content() == null
                || message.content().isBlank()
                || message.timestamp() == null
                || message.timestamp().isBlank()) {

            throw new IllegalArgumentException(
                    "Dữ liệu tin nhắn không hợp lệ"
            );
        }

        return message;
    }

    // ==================== AT03: HISTORY ====================

    private void handleHistory(
            ChatClient source,
            String requestId,
            String requestType,
            JsonObject data
    ) {

        if (historyRequestId == null
                || !historyRequestId.equals(requestId)
                || currentRoomId <= 0) {

            return;
        }

        long roomId =
                data.get("roomId").getAsLong();

        // Không hiển thị lịch sử phòng khác.
        if (roomId != currentRoomId) {
            return;
        }

        int batchIndex =
                data.get("batchIndex").getAsInt();

        JsonElement doneElement = data.get("done");

        if (doneElement == null
                || !doneElement.isJsonPrimitive()
                || !doneElement.getAsJsonPrimitive().isBoolean()) {

            throw new IllegalArgumentException(
                    "Trạng thái HISTORY không hợp lệ"
            );
        }

        boolean done = doneElement.getAsBoolean();

        // Bỏ qua batch đã xử lý.
        if (batchIndex >= 0
                && batchIndex < nextHistoryBatch) {
            return;
        }

        if (batchIndex != nextHistoryBatch) {

            throw new IllegalArgumentException(
                    "Thứ tự HISTORY không hợp lệ"
            );
        }

        List<ChatMessage> history = new ArrayList<>();

        for (JsonElement element
                : data.getAsJsonArray("messages")) {

            ChatMessage message = parseChatMessage(
                    element.getAsJsonObject()
            );

            if (message.roomId() == currentRoomId) {

                history.add(message);
            }
        }

        boolean reloading = "GET_HISTORY".equals(requestType);

        if (reloading) {
            // Không xóa transcript cũ khi mới nhận một phần lịch sử.
            pendingReloadHistory.addAll(history);
        } else if (chatFrame != null) {
            // Giữ nguyên cách tải lịch sử ban đầu của JOIN_ROOM (AT03).
            if (batchIndex == 0) {
                chatFrame.beginHistory();
                chatFrame.setInputEnabled(false);
            }
            for (ChatMessage message : history) {
                chatFrame.appendMessage(message);
            }
        }

        nextHistoryBatch++;

        if (done) {

            if (reloading && chatFrame != null) {
                // Toàn bộ batch đã hợp lệ. Commit snapshot trên EDT rồi
                // mới nối các tin nhắn và sự kiện live trong finishHistory().
                chatFrame.beginHistory();
                for (ChatMessage message : pendingReloadHistory) {
                    chatFrame.appendMessage(message);
                }
            }

            finishRequest(requestId, requestType);
            finishHistory();

        } else {

            // Gia hạn thời gian chờ batch tiếp theo.
            startRoomTimeout(source, requestId, requestType);
        }
    }

    // Dùng chung cho JOIN_HISTORY và GET_HISTORY. Nếu tải lại lỗi hoặc
    // timeout, snapshot chưa hoàn tất bị bỏ đi; nội dung cũ vẫn còn.
    // Các tin nhắn và sự kiện live đã nhận vẫn được hiển thị.
    private void finishHistory() {
        historyRequestId = null;
        nextHistoryBatch = 0;

        if (chatFrame != null) {
            for (Consumer<ChatFrame> event : bufferedChatEvents) {
                event.accept(chatFrame);
            }
            chatFrame.setInputEnabled(true);
        }

        pendingReloadHistory.clear();
        bufferedChatEvents.clear();
    }

    // ==================== AT03: GỬI TIN ====================

    public void sendChat(String content) {

        if (deferToEdt(() -> sendChat(content))) {
            return;
        }

        if (chatFrame == null
                || currentRoomId <= 0
                || historyRequestId != null
                || pending.containsValue("LEAVE_ROOM")) {

            return;
        }

        if (content == null
                || content.isBlank()
                || content.length() > 1000) {

            showError(
                    "Tin nhắn phải có nội dung "
                    + "và không quá 1000 ký tự."
            );

            return;
        }

        JsonObject data = new JsonObject();

        data.addProperty("roomId", currentRoomId);
        data.addProperty("content", content);

        String requestId = sendRequest(
                "SEND_MESSAGE",
                data
        );

        if (requestId != null) {

            startSendTimeout(client, requestId);
        }

        // Không tự thêm tin nhắn vào giao diện.
        // Chờ NEW_MESSAGE từ Server.
    }

    // ==================== AT03: NHẬN TIN ====================

    private void handleNewMessage(WireMessage response) {

        if (currentRoomId <= 0) {
            return;
        }

        ChatMessage message =
                parseChatMessage(response.data());

        // Tin nhắn phải thuộc đúng phòng hiện tại.
        if (message.roomId() != currentRoomId) {
            return;
        }

        String requestId = response.requestId();

        if (requestId != null) {

            finishRequest(
                    requestId,
                    "SEND_MESSAGE"
            );
        }

        if (chatFrame == null) {
            return;
        }

        displayChatEvent(frame -> frame.appendMessage(message));
    }

    // ==================== AT03: RỜI PHÒNG ====================

    public void leaveRoom() {

        if (deferToEdt(this::leaveRoom)) {
            return;
        }

        if (chatFrame == null
                || currentRoomId <= 0
                || pending.containsValue("LEAVE_ROOM")) {

            return;
        }

        if (historyRequestId != null) {

            showError(
                    "Vui lòng chờ tải xong lịch sử phòng."
            );

            return;
        }

        JsonObject data = new JsonObject();

        data.addProperty("roomId", currentRoomId);

        String requestId = sendRequest(
                "LEAVE_ROOM",
                data
        );

        if (requestId != null) {

            chatFrame.setInputEnabled(false);

            startRoomTimeout(
                    client,
                    requestId,
                    "LEAVE_ROOM"
            );
        }

        // Chưa chuyển màn hình ở đây.
        // Chờ Server trả LEAVE_OK.
    }

    private void handleLeaveOk(JsonObject data) {

        long roomId = data.get("roomId").getAsLong();

        if (currentRoomId <= 0
                || roomId != currentRoomId) {

            throw new IllegalArgumentException(
                    "Phản hồi LEAVE_OK không hợp lệ"
            );
        }

        clearSendRequests();
        clearMembersRequests();

        if (chatFrame != null) {

            chatFrame.dispose();
            chatFrame = null;
        }

        if (roomListFrame != null) {

            roomListFrame.dispose();
            roomListFrame = null;
        }

        currentRoomId = -1;
        requestedRoomId = -1;

        historyRequestId = null;
        nextHistoryBatch = 0;

        pendingReloadHistory.clear();
        bufferedChatEvents.clear();

        // Mở lại lobby bằng kết nối TCP hiện tại.
        showLobby();
    }

    // ==================== LỖI VÀ ĐÓNG KẾT NỐI ====================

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

        stopLoginTimeout();

        stopRoomTimeout();

        clearSendRequests();
        clearMembersRequests();

        ChatClient oldClient = client;

        client = null;

        pending.clear();

        nickname = null;

        currentRoomId = -1;
        requestedRoomId = -1;

        historyRequestId = null;
        nextHistoryBatch = 0;

        pendingReloadHistory.clear();
        bufferedChatEvents.clear();

        if (oldClient != null) {
            oldClient.close();
        }
    }

    void shutdown() {

        if (deferToEdt(this::shutdown)) {
            return;
        }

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

        if (deferToEdt(this::logout)) {
            return;
        }

        shutdown();

        start();
    }

    // ==================== AT04: EVENTS VÀ TẢI LẠI LỊCH SỬ ====================

    private void displayChatEvent(Consumer<ChatFrame> event) {
        if (chatFrame == null) {
            return;
        }
        if (historyRequestId != null) {
            bufferedChatEvents.add(event);
        } else {
            event.accept(chatFrame);
        }
    }

    private void handleMembers(WireMessage message) {
        if (chatFrame == null || currentRoomId <= 0
                || message.data().get("roomId").getAsLong() != currentRoomId) {
            return;
        }

        List<String> members = new ArrayList<>();
        for (JsonElement member : message.data().getAsJsonArray("members")) {
            members.add(member.getAsString());
        }
        if (message.requestId() != null) {
            finishRequest(message.requestId(), "LIST_MEMBERS");
        }
        chatFrame.replaceMembers(members);
    }

    private void handleRoomEvent(JsonObject data) {
        if (chatFrame == null || currentRoomId <= 0
                || data.get("roomId").getAsLong() != currentRoomId) {
            return;
        }

        String event = data.get("event").getAsString();
        String member = data.get("nickname").getAsString();
        if (member.isBlank()
                || !List.of("JOINED", "LEFT", "DISCONNECTED").contains(event)) {
            return;
        }

        displayChatEvent(frame -> frame.appendSystemEvent(event, member));
    }

    public void requestHistory() {
        if (deferToEdt(this::requestHistory)) {
            return;
        }

        if (chatFrame == null || currentRoomId <= 0
                || historyRequestId != null
                || pending.containsValue("LEAVE_ROOM")) {
            return;
        }

        JsonObject data = new JsonObject();
        data.addProperty("roomId", currentRoomId);
        String requestId = sendRequest("GET_HISTORY", data);
        if (requestId == null) {
            return;
        }

        historyRequestId = requestId;
        nextHistoryBatch = 0;
        pendingReloadHistory.clear();
        bufferedChatEvents.clear();
        chatFrame.setInputEnabled(false);

        startRoomTimeout(client, requestId, "GET_HISTORY");
    }

    public void requestMembers() {
        if (deferToEdt(this::requestMembers)) {
            return;
        }

        if (chatFrame == null || currentRoomId <= 0
                || pending.containsValue("LEAVE_ROOM")
                || pending.containsValue("LIST_MEMBERS")) {
            return;
        }

        JsonObject data = new JsonObject();
        data.addProperty("roomId", currentRoomId);
        String requestId = sendRequest("LIST_MEMBERS", data);
        if (requestId != null) {
            startMembersTimeout(client, requestId);
        }
    }
}
