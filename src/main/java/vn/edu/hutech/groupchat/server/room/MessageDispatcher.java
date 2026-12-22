package vn.edu.hutech.groupchat.server.room;

import java.sql.SQLException;
import java.time.Instant;
import vn.edu.hutech.groupchat.common.ChatMessage;
import vn.edu.hutech.groupchat.common.Protocol;
import vn.edu.hutech.groupchat.server.ClientSession;
import vn.edu.hutech.groupchat.server.storage.MessageRepository;

public class MessageDispatcher {

    // Called with the RoomManager lock held, after membership and content validation.
    static void dispatch(MessageRepository messages, ChatRoom room, ClientSession sender,
                         String requestId, String content) throws SQLException {
        ChatMessage saved = messages.saveMessage(room.snapshot().roomId(), sender.nickname(),
                content, Instant.now().toString());
        for (ClientSession recipient : room.recipients()) {
            String id = recipient == sender ? requestId : null;
            recipient.send(Protocol.response("NEW_MESSAGE", id,
                    Protocol.GSON.toJsonTree(saved).getAsJsonObject()));
        }
    }
}
