package vn.edu.hutech.groupchat.common;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CommonContractTest {

    @Test
    void roomInfoStoresCorrectValues() {
        RoomInfo room = new RoomInfo(1L, "Java", 3);

        assertEquals(1L, room.roomId());
        assertEquals("Java", room.roomName());
        assertEquals(3, room.memberCount());
    }

    @Test
    void chatMessageStoresCorrectValues() {
        ChatMessage message = new ChatMessage(
                10L,
                1L,
                "Alice",
                "Hello",
                "2026-12-18T05:00:00Z"
        );

        assertEquals(10L, message.id());
        assertEquals(1L, message.roomId());
        assertEquals("Alice", message.sender());
        assertEquals("Hello", message.content());
        assertEquals("2026-12-18T05:00:00Z",
                     message.timestamp());
    }

    @Test
    void gsonPreservesNullRequestId() {
        JsonObject data = new JsonObject();
        data.addProperty("roomId", 1L);

        WireMessage message =
                new WireMessage("MEMBERS", null, data);

        String json = Protocol.GSON.toJson(message);

        JsonObject result =
                JsonParser.parseString(json).getAsJsonObject();

        assertEquals("MEMBERS",
                     result.get("type").getAsString());

        assertTrue(result.get("requestId").isJsonNull());

        assertEquals(1L,
                     result.getAsJsonObject("data")
                           .get("roomId").getAsLong());
    }
}