package vn.edu.hutech.groupchat.common;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProtocolTest {

    @Test
    void requestsHaveUniqueIds() {
        JsonObject data = new JsonObject();
        data.addProperty("nickname", "Thu");

        WireMessage first = Protocol.request("LOGIN", data);
        WireMessage second = Protocol.request("LOGIN", data);

        assertEquals("LOGIN", first.type());
        assertNotEquals(first.requestId(), second.requestId());
        assertDoesNotThrow(() -> UUID.fromString(first.requestId()));
        assertEquals("Thu", first.data().get("nickname").getAsString());
    }

    @Test
    void responsePreservesRequestId() {
        WireMessage request =
                Protocol.request("LOGIN", new JsonObject());

        JsonObject data = new JsonObject();
        data.addProperty("nickname", "Thu");

        WireMessage response = Protocol.response(
                "LOGIN_OK", request.requestId(), data
        );

        assertEquals("LOGIN_OK", response.type());
        assertEquals(request.requestId(), response.requestId());
    }

    @Test
    void eventHasNullRequestId() {
        WireMessage event =
                Protocol.event("MEMBERS", new JsonObject());

        assertNull(event.requestId());

        JsonObject json = JsonParser.parseString(
                Protocol.encode(event)
        ).getAsJsonObject();

        assertTrue(json.get("requestId").isJsonNull());
    }

    @Test
    void errorContainsCodeAndMessage() {
        WireMessage error = Protocol.error(
                "request-1",
                "NICKNAME_TAKEN",
                "Tên đã được sử dụng"
        );

        assertEquals("ERROR", error.type());
        assertEquals("request-1", error.requestId());
        assertEquals("NICKNAME_TAKEN",
                     error.data().get("code").getAsString());
        assertEquals("Tên đã được sử dụng",
                     error.data().get("message").getAsString());
    }

    @Test
    void encodeDecodePreservesUnicodeAndNewline() {
        JsonObject data = new JsonObject();
        data.addProperty("content", "Xin chào!\nThử nghiệm");

        WireMessage original =
                Protocol.request("SEND_MESSAGE", data);

        String encoded = Protocol.encode(original);

        assertFalse(encoded.contains("\n"));
        assertFalse(encoded.contains("\r"));

        WireMessage decoded = Protocol.decode(encoded);

        assertEquals(original, decoded);
    }

    @Test
    void rejectsInvalidMessages() {
        List<String> invalidMessages = List.of(
                "",
                "not-json",
                "[]",
                "{}",
                "{\"type\":123,\"requestId\":\"r1\",\"data\":{}}",
                "{\"type\":\"\",\"requestId\":\"r1\",\"data\":{}}",
                "{\"type\":\"LOGIN\",\"data\":{}}",
                "{\"type\":\"LOGIN\",\"requestId\":123,\"data\":{}}",
                "{\"type\":\"LOGIN\",\"requestId\":\"\",\"data\":{}}",
                "{\"type\":\"LOGIN\",\"requestId\":\"r1\",\"data\":[]}",
                "{\"type\":\"LOGIN\",\"requestId\":\"r1\",\"data\":null}",
                "{type:\"LOGIN\",requestId:\"r1\",data:{}}"
        );

        for (String json : invalidMessages) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> Protocol.decode(json)
            );
        }
    }
}