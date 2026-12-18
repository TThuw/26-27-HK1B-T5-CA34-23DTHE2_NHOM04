package vn.edu.hutech.groupchat.common;

public record RoomInfo(
        long roomId,
        String roomName,
        int memberCount
) {
}