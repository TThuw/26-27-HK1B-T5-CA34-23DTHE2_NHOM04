package vn.edu.hutech.groupchat.server.storage;

import java.sql.SQLException;
import java.util.List;
import vn.edu.hutech.groupchat.common.RoomInfo;

public interface RoomRepository {

    List<RoomInfo> loadRooms() throws SQLException;

    RoomInfo createRoom(String roomName) throws SQLException;
}