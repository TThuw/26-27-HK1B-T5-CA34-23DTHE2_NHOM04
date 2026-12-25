package vn.edu.hutech.groupchat.server;

import java.util.concurrent.TimeUnit;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.logging.ConsoleHandler;
import java.util.logging.Handler;
import java.nio.file.Path;
import java.sql.SQLException;
import vn.edu.hutech.groupchat.server.room.RoomManager;
import vn.edu.hutech.groupchat.server.storage.SqliteStore;

public class ChatServer {

    private static final Logger LOGGER
            = Logger.getLogger(ChatServer.class.getName());

    private static final int DEFAULT_PORT = 5000;

    private final ServerSocket serverSocket;

    private final ExecutorService executor
            = Executors.newCachedThreadPool();

    private final Set<ClientHandler> activeClients
            = ConcurrentHashMap.newKeySet();

    private final UserManager userManager = new UserManager();

    private final RequestRouter router;

    private volatile boolean closed = false;

    ChatServer(int port, Path dbPath)
            throws IOException, SQLException {

        SqliteStore store = new SqliteStore(dbPath);
        store.initialize();

        RoomManager roomManager = new RoomManager(store, store);
        roomManager.initialize();

        router = new RequestRouter(userManager, roomManager);

        serverSocket = new ServerSocket();

        try {
            serverSocket.bind(
                    new InetSocketAddress("0.0.0.0", port)
            );
        } catch (IOException | RuntimeException ex) {
            try {
                serverSocket.close();
            } catch (IOException closeError) {
                ex.addSuppressed(closeError);
            }
            throw ex;
        }
    }

    int port() {
        return serverSocket.getLocalPort();
    }

    void serve() throws IOException {
        LOGGER.info("TCP Server đang chạy tại cổng " + port());

        LOGGER.info("Các module lưu trữ và quản lý phòng đã khởi tạo");

        while (!closed) {
            Socket socket;

            try {
                socket = serverSocket.accept();
            } catch (SocketException ex) {
                if (closed) {
                    break;
                }
                throw ex;
            }

            synchronized (this) {
                if (closed) {
                    socket.close();
                    break;
                }

                ClientHandler handler
                        = new ClientHandler(socket, router);

                activeClients.add(handler);

                try {
                    executor.execute(() -> {
                        try {
                            handler.run();
                        } finally {
                            activeClients.remove(handler);
                        }
                    });
                } catch (RuntimeException ex) {
                    activeClients.remove(handler);
                    handler.closeConnection();
                    throw ex;
                }
            }
        }
    }

    void close() {
        synchronized (this) {
            if (closed) {
                return;
            }

            closed = true;

            try {
                serverSocket.close();
            } catch (IOException ex) {
                LOGGER.log(Level.WARNING,
                        "Không thể đóng ServerSocket", ex);
            }

            for (ClientHandler handler : activeClients) {
                handler.closeConnection();
            }

            executor.shutdown();
        }

        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                LOGGER.warning(
                        "Các luồng Client chưa kết thúc, tiến hành dừng cưỡng chế"
                );

                executor.shutdownNow();

                if (!executor.awaitTermination(2, TimeUnit.SECONDS)) {
                    LOGGER.warning(
                            "Server đã ngừng nhận kết nối nhưng vẫn còn luồng chưa kết thúc"
                    );
                    return;
                }
            }

            LOGGER.info("TCP Server đã dừng");

        } catch (InterruptedException ex) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();

            LOGGER.log(
                    Level.WARNING,
                    "Quá trình chờ dừng Server bị gián đoạn",
                    ex
            );
        }
    }

    boolean isTerminated() {
        return serverSocket.isClosed()
                && executor.isTerminated()
                && activeClients.isEmpty();
    }

    private static void configureConsoleEncoding() {
        for (Handler handler : Logger.getLogger("").getHandlers()) {
            if (handler instanceof ConsoleHandler) {
                try {
                    handler.setEncoding(StandardCharsets.UTF_8.name());
                } catch (UnsupportedEncodingException ex) {
                    throw new IllegalStateException(ex);
                }
            }
        }
    }

    public static void main(String[] args) {
        configureConsoleEncoding();

        int port = DEFAULT_PORT;

        if (args.length > 0) {
            try {
                port = Integer.parseInt(args[0]);

                if (port < 1 || port > 65535) {
                    throw new IllegalArgumentException();
                }

            } catch (IllegalArgumentException ex) {
                LOGGER.severe("Cổng TCP không hợp lệ");
                return;
            }
        }

        try {
            ChatServer server = new ChatServer(
                    port, Path.of("data", "groupchat.db")
            );
            Thread shutdownHook = new Thread(
                    server::close, "server-shutdown"
            );

            Runtime.getRuntime().addShutdownHook(shutdownHook);

            try {
                server.serve();
            } finally {
                server.close();

                try {
                    Runtime.getRuntime()
                            .removeShutdownHook(shutdownHook);
                } catch (IllegalStateException ignored) {
                    // JVM đang trong quá trình tắt.
                }
            }

        } catch (SQLException ex) {
            LOGGER.log(Level.SEVERE,
                    "Không thể khởi tạo cơ sở dữ liệu", ex);

        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE,
                    "Không thể vận hành TCP Server", ex);
        }
    }
}
