package vn.edu.hutech.groupchat.server;

import java.util.logging.Level;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Set;
import java.util.logging.Logger;
import vn.edu.hutech.groupchat.common.Protocol;
import vn.edu.hutech.groupchat.common.WireMessage;
import vn.edu.hutech.groupchat.server.room.RoomManager;

public class RequestRouter {

    private static final Logger LOGGER
            = Logger.getLogger(RequestRouter.class.getName());

    private static final Set<String> ROOM_REQUESTS = Set.of(
            "LIST_ROOMS",
            "CREATE_ROOM",
            "JOIN_ROOM",
            "LEAVE_ROOM",
            "SEND_MESSAGE",
            "GET_HISTORY",
            "LIST_MEMBERS"
    );

    private final UserManager userManager;
    private final RoomManager roomManager;

    RequestRouter(UserManager userManager, RoomManager roomManager) {
        this.userManager = userManager;
        this.roomManager = roomManager;
    }

    void handle(ClientHandler session, WireMessage request) {

        String requestId = request.requestId();
        String type = request.type();

        if (requestId == null || requestId.isBlank()) {

            sendError(
                    session, null, "BAD_REQUEST",
                    "Yêu cầu không có requestId"
            );

            return;
        }

        if ("LOGIN".equals(type)) {

            login(session, request);
            return;
        }

        if (!ROOM_REQUESTS.contains(type)) {

            sendError(
                    session, requestId, "BAD_REQUEST",
                    "Loại yêu cầu không được hỗ trợ"
            );

            return;
        }

        if (session.nickname() == null) {

            sendError(
                    session, requestId, "NOT_LOGGED_IN",
                    "Vui lòng đăng nhập trước"
            );

            return;
        }

        roomManager.handle(session, request);
    }

    private void login(ClientHandler session, WireMessage request) {

        String requestId = request.requestId();

        if (session.nickname() != null) {

            sendError(
                    session, requestId, "ALREADY_LOGGED_IN",
                    "Client đã đăng nhập"
            );

            return;
        }

        JsonElement nicknameValue = request.data().get("nickname");

        if (nicknameValue == null
                || !nicknameValue.isJsonPrimitive()
                || !nicknameValue.getAsJsonPrimitive().isString()) {

            sendError(
                    session, requestId, "BAD_REQUEST",
                    "Thiếu nickname hoặc nickname sai kiểu dữ liệu"
            );

            return;
        }

        String nickname = UserManager.normalizeNickname(
                nicknameValue.getAsString()
        );

        if (nickname == null) {

            sendError(
                    session, requestId, "INVALID_NICKNAME",
                    "Nickname phải từ 1 đến 24 ký tự hợp lệ"
            );

            return;
        }

        if (!userManager.register(nickname, session)) {

            sendError(
                    session, requestId, "NICKNAME_TAKEN",
                    "Nickname đã được sử dụng"
            );

            return;
        }

        session.setNickname(nickname);

        JsonObject data = new JsonObject();
        data.addProperty("nickname", nickname);

        session.send(
                Protocol.response("LOGIN_OK", requestId, data)
        );

        LOGGER.info(
                "Login successful: "
                + session.sessionId()
                + " - " + nickname
        );
    }

    private void sendError(ClientHandler session,
            String requestId,
            String code,
            String message) {

        session.send(
                Protocol.error(requestId, code, message)
        );
    }

    void disconnect(ClientHandler session) {
        try {
            roomManager.disconnect(session);

        } catch (RuntimeException ex) {
            LOGGER.log(
                    Level.WARNING,
                    "Room cleanup error: " + session.sessionId(),
                    ex
            );

        } finally {
            String nickname = session.nickname();

            if (nickname != null
                    && userManager.remove(nickname, session)) {

                LOGGER.info(
                        "Đã giải phóng nickname: "
                        + nickname
                        + " - phiên: "
                        + session.sessionId()
                );
            }
        }
    }
}
