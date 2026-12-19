package vn.edu.hutech.groupchat.common;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.Strictness;
import java.util.UUID;

public final class Protocol {

    public static final Gson GSON = new GsonBuilder()
            .serializeNulls()
            .setStrictness(Strictness.STRICT)
            .create();

    private Protocol() {
    }

    public static WireMessage request(String type, JsonObject data) {
        return response(type, UUID.randomUUID().toString(), data);
    }

    public static WireMessage response(String type, String requestId,
                                       JsonObject data) {
        return validate(new WireMessage(type, requestId, data));
    }

    public static WireMessage event(String type, JsonObject data) {
        return response(type, null, data);
    }

    public static WireMessage error(String requestId, String code,
                                    String message) {
        JsonObject data = new JsonObject();
        data.addProperty("code", code);
        data.addProperty("message", message);

        return response("ERROR", requestId, data);
    }

    public static String encode(WireMessage message) {
        return GSON.toJson(validate(message));
    }

    public static WireMessage decode(String line) {
        if (line == null || line.isBlank()) {
            throw new IllegalArgumentException("Empty JSON message");
        }

        try {
            JsonElement root = GSON.fromJson(line, JsonElement.class);

            if (root == null || !root.isJsonObject()) {
                throw new IllegalArgumentException("Expected JSON object");
            }

            JsonObject json = root.getAsJsonObject();

            JsonElement type = json.get("type");
            JsonElement requestId = json.get("requestId");
            JsonElement data = json.get("data");

            if (!isString(type)) {
                throw new IllegalArgumentException("Invalid message type");
            }

            if (requestId == null
                    || (!requestId.isJsonNull() && !isString(requestId))) {
                throw new IllegalArgumentException("Invalid requestId");
            }

            if (data == null || !data.isJsonObject()) {
                throw new IllegalArgumentException("Invalid message data");
            }

            return validate(new WireMessage(
                    type.getAsString(),
                    requestId.isJsonNull()
                            ? null : requestId.getAsString(),
                    data.getAsJsonObject()
            ));

        } catch (JsonParseException e) {
            throw new IllegalArgumentException("Invalid JSON message", e);
        }
    }

    private static boolean isString(JsonElement element) {
        return element != null
                && element.isJsonPrimitive()
                && element.getAsJsonPrimitive().isString();
    }

    private static WireMessage validate(WireMessage message) {
        if (message == null) {
            throw new IllegalArgumentException("Message is null");
        }

        if (message.type() == null || message.type().isBlank()) {
            throw new IllegalArgumentException("Message type is empty");
        }

        if (message.requestId() != null
                && message.requestId().isBlank()) {
            throw new IllegalArgumentException("Request ID is empty");
        }

        if (message.data() == null) {
            throw new IllegalArgumentException("Message data is null");
        }

        return message;
    }
}