package vn.edu.hutech.groupchat.common;

import com.google.gson.JsonObject;

public record WireMessage(
        String type,
        String requestId,
        JsonObject data
) {
}