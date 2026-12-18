package vn.edu.hutech.groupchat.server.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SqliteStorePersistenceTest {
    @TempDir Path tempDir;

    @Test
    void reopensBothRoomsWithUnicodeAndOrderedSeparateHistory() throws Exception {
        var db = tempDir.resolve("persistence.db");
        var first = new SqliteStore(db);
        first.initialize();

        var roomA = first.createRoom("Phòng A");
        var roomB = first.createRoom("Phòng B");
        var time = "2026-12-18T00:00:00Z";

        var a1 = first.saveMessage(roomA.roomId(), "Huy", "Xin chào tiếng Việt", time);
        var b1 = first.saveMessage(roomB.roomId(), "Thư", "Chỉ hiện ở phòng B", time);
        var a2 = first.saveMessage(roomA.roomId(), "Huy", "Tin thứ hai", time);
        assertTrue(a1.id() < b1.id() && b1.id() < a2.id(), "Message IDs must grow.");

        var reopened = new SqliteStore(db);
        reopened.initialize();

        assertEquals(List.of(roomA, roomB), reopened.loadRooms());
        var historyA = reopened.loadHistory(roomA.roomId());
        var historyB = reopened.loadHistory(roomB.roomId());
        assertEquals(List.of(a1, a2), historyA);
        assertEquals(List.of(b1), historyB);
        assertEquals("Xin chào tiếng Việt", historyA.get(0).content());
        assertEquals("Chỉ hiện ở phòng B", historyB.get(0).content());
    }
}
