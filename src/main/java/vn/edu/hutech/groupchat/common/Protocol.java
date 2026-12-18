package vn.edu.hutech.groupchat.common;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;

public final class Protocol {

    public static final Gson GSON =
            new GsonBuilder().serializeNulls().create();

    private Protocol() {
    }

    public static WireMessage request(String type, JsonObject data) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    public static WireMessage response(String type, String requestId,
                                       JsonObject data) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    public static WireMessage event(String type, JsonObject data) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    public static WireMessage error(String requestId, String code,
                                    String message) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    public static String encode(WireMessage message) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    public static WireMessage decode(String line) {
        throw new UnsupportedOperationException("Not implemented yet");
    }
}