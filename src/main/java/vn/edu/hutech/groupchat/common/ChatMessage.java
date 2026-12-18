package vn.edu.hutech.groupchat.common;

public record ChatMessage(
        long id,
        long roomId,
        String sender,
        String content,
        String timestamp
) {
}