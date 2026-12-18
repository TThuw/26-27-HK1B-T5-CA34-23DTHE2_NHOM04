package vn.edu.hutech.groupchat.server.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import vn.edu.hutech.groupchat.common.ChatMessage;
import vn.edu.hutech.groupchat.common.RoomInfo;

public class SqliteStore implements RoomRepository, MessageRepository {
    private final Path dbPath;

    public SqliteStore(Path dbPath) {
        this.dbPath = dbPath.toAbsolutePath().normalize();
    }

    public void initialize() throws SQLException {
        try {
            Files.createDirectories(dbPath.getParent());
        } catch (IOException ex) {
            throw new SQLException("Cannot create SQLite directory", ex);
        }

        write(conn -> {
            try (var sql = conn.createStatement()) {
                sql.execute("""
                    CREATE TABLE IF NOT EXISTS rooms (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        name TEXT NOT NULL,
                        name_key TEXT NOT NULL UNIQUE
                    )
                    """);
                sql.execute("""
                    CREATE TABLE IF NOT EXISTS messages (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        room_id INTEGER NOT NULL REFERENCES rooms(id),
                        sender TEXT NOT NULL,
                        content TEXT NOT NULL,
                        sent_at TEXT NOT NULL
                    )
                    """);
                sql.execute("CREATE INDEX IF NOT EXISTS idx_messages_room_id ON messages(room_id, id)");
            }
            return null;
        });
    }

    @Override
    public List<RoomInfo> loadRooms() throws SQLException {
        var rooms = new ArrayList<RoomInfo>();
        try (var conn = open();
             var query = conn.prepareStatement("SELECT id, name FROM rooms ORDER BY id ASC");
             var rows = query.executeQuery()) {
            while (rows.next()) rooms.add(new RoomInfo(rows.getLong("id"), rows.getString("name"), 0));
        }
        return rooms;
    }

    @Override
    public RoomInfo createRoom(String roomName) throws SQLException {
        return write(conn -> {
            try (var query = conn.prepareStatement("INSERT INTO rooms(name, name_key) VALUES (?, ?)")) {
                query.setString(1, roomName);
                query.setString(2, roomName.toLowerCase(Locale.ROOT));
                query.executeUpdate();
            }
            return new RoomInfo(lastId(conn), roomName, 0);
        });
    }

    @Override
    public ChatMessage saveMessage(long roomId, String sender, String content, String timestamp)
            throws SQLException {
        return write(conn -> {
            try (var query = conn.prepareStatement(
                    "INSERT INTO messages(room_id, sender, content, sent_at) VALUES (?, ?, ?, ?)")) {
                query.setLong(1, roomId);
                query.setString(2, sender);
                query.setString(3, content);
                query.setString(4, timestamp);
                query.executeUpdate();
            }
            return new ChatMessage(lastId(conn), roomId, sender, content, timestamp);
        });
    }

    @Override
    public List<ChatMessage> loadHistory(long roomId) throws SQLException {
        var history = new ArrayList<ChatMessage>();
        try (var conn = open();
             var query = conn.prepareStatement(
                     "SELECT id, sender, content, sent_at FROM messages WHERE room_id = ? ORDER BY id ASC")) {
            query.setLong(1, roomId);
            try (var rows = query.executeQuery()) {
                while (rows.next()) {
                    history.add(new ChatMessage(rows.getLong("id"), roomId, rows.getString("sender"),
                            rows.getString("content"), rows.getString("sent_at")));
                }
            }
        }
        return history;
    }

    private Connection open() throws SQLException {
        var conn = DriverManager.getConnection("jdbc:sqlite:" + dbPath);
        try {
            try (var sql = conn.createStatement()) {
                sql.execute("PRAGMA foreign_keys = ON");
                sql.execute("PRAGMA busy_timeout = 5000");
            }
            return conn;
        } catch (SQLException ex) {
            try { conn.close(); } catch (SQLException closeError) { ex.addSuppressed(closeError); }
            throw ex;
        }
    }

    private static long lastId(Connection conn) throws SQLException {
        try (var sql = conn.createStatement();
             var row = sql.executeQuery("SELECT last_insert_rowid()")) {
            if (!row.next()) throw new SQLException("SQLite did not return the inserted ID");
            return row.getLong(1);
        }
    }

    private <T> T write(SqlWork<T> work) throws SQLException {
        try (var conn = open()) {
            conn.setAutoCommit(false);
            try {
                T result = work.run(conn);
                conn.commit();
                return result;
            } catch (SQLException | RuntimeException ex) {
                try { conn.rollback(); } catch (SQLException rollbackError) { ex.addSuppressed(rollbackError); }
                throw ex;
            }
        }
    }

    @FunctionalInterface
    private interface SqlWork<T> {
        T run(Connection conn) throws SQLException;
    }
}
