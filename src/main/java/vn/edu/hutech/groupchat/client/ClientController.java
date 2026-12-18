package vn.edu.hutech.groupchat.client;

import com.google.gson.JsonObject;
import vn.edu.hutech.groupchat.common.Protocol;
import vn.edu.hutech.groupchat.common.WireMessage;

import javax.swing.SwingUtilities;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

public class ClientController {

    private volatile ChatClient client;

    private LoginFrame loginFrame;
    private RoomListFrame roomListFrame;

    private String nickname;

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

    private void handleMessage(
            ChatClient source,
            WireMessage message
    ) {

        if (client != source) {
            return;
        }

        String requestId = message.requestId();

        String requestType = pending.get(requestId);

        if (requestId != null && requestType == null) {
            return;
        }

        try {

            boolean keepPending =
                    "JOIN_OK".equals(message.type())
                    || ("HISTORY".equals(message.type())
                    && !message.data().get("done").getAsBoolean());

            if (!keepPending && requestId != null) {

                pending.remove(requestId);
            }

            switch (message.type()) {

                case "LOGIN_OK" -> {

                    if ("LOGIN".equals(requestType)) {

                        nickname = message.data()
                                .get("nickname")
                                .getAsString();

                        loginFrame.dispose();
                        loginFrame = null;

                        showLobby();
                    }
                }

                case "ERROR" -> {

                    String error = message.data()
                            .get("message")
                            .getAsString();

                    if ("LOGIN".equals(requestType)) {

                        loginFailed(source, error);

                    } else {

                        showError(error);
                    }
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

    private void showLobby() {

        roomListFrame = new RoomListFrame(
                this, nickname
        );

        roomListFrame.setVisible(true);

        refreshRooms();
    }

    private boolean sendRequest(
            String type,
            JsonObject data
    ) {

        if (client == null || !client.isConnected()) {

            showError("Client chưa kết nối Server");

            return false;
        }

        WireMessage request =
                Protocol.request(type, data);

        pending.put(request.requestId(), type);

        if (!client.send(request)) {

            pending.remove(request.requestId());

            showError("Không thể gửi yêu cầu");

            return false;
        }

        return true;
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

        loginFrame.showError(reason);
    }

    private void showError(String message) {

        if (roomListFrame != null) {

            roomListFrame.showError(message);

        } else if (loginFrame != null) {

            loginFrame.showError(message);
        }
    }

    private void closeConnection() {

        ChatClient oldClient = client;

        client = null;

        pending.clear();

        nickname = null;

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
    }

    public void logout() {

        shutdown();

        start();
    }

    public void refreshRooms() {
        // Bổ sung trong AT02.
    }

    public void createRoom(String roomName) {
        // Bổ sung trong AT02.
    }

    public void joinRoom(long roomId) {
        // Bổ sung trong AT02.
    }

    public void leaveRoom() {
        // Bổ sung trong AT03.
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