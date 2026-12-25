package vn.edu.hutech.groupchat.server;

import java.util.logging.Level;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;
import vn.edu.hutech.groupchat.common.Protocol;
import vn.edu.hutech.groupchat.common.WireMessage;

public class ClientHandler implements Runnable, ClientSession {

    private static final Logger LOGGER
            = Logger.getLogger(ClientHandler.class.getName());

    private static final int MAX_LINE_LENGTH = 16384;

    private boolean skipLineFeed;

    private static final class LineTooLongException
            extends IOException {
    }

    private final String sessionId = UUID.randomUUID().toString();
    private final Socket socket;
    private final RequestRouter router;

    private final AtomicBoolean closing = new AtomicBoolean(false);

    private final BlockingQueue<Outbound> queue
            = new LinkedBlockingQueue<>(4096);

    private volatile String nickname;

    private record Outbound(
            WireMessage message,
            boolean closeAfterWrite) {

    }

    ClientHandler(Socket socket, RequestRouter router) {
        this.socket = socket;
        this.router = router;
    }

    @Override
    public String sessionId() {
        return sessionId;
    }

    @Override
    public String nickname() {
        return nickname;
    }

    void setNickname(String nickname) {
        this.nickname = nickname;
    }

    @Override
    public boolean send(WireMessage message) {
        return enqueue(message, false);
    }

    private boolean enqueue(WireMessage message,
            boolean closeAfterWrite) {

        if (message == null || closing.get()) {
            return false;
        }

        if (!queue.offer(new Outbound(message, closeAfterWrite))) {
            closeConnection();
            return false;
        }

        return !closing.get();
    }

    @Override
    public void run() {

        Thread writerThread = null;

        LOGGER.info("Client connected: " + sessionId);

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(
                        socket.getInputStream(),
                        StandardCharsets.UTF_8
                ))) {

            BufferedWriter writer = new BufferedWriter(
                    new OutputStreamWriter(
                            socket.getOutputStream(),
                            StandardCharsets.UTF_8
                    )
            );

            writerThread = new Thread(
                    () -> writeLoop(writer),
                    "server-writer-" + sessionId
            );

            writerThread.setDaemon(true);
            writerThread.start();

            while (!closing.get()) {

                String line;

                try {
                    line = readBoundedLine(reader);
                } catch (LineTooLongException ex) {
                    rejectAndClose(
                            "Thông điệp vượt quá giới hạn",
                            writerThread
                    );
                    break;
                }

                if (line == null) {
                    break;
                }

                WireMessage request;

                try {
                    request = Protocol.decode(line);

                } catch (IllegalArgumentException e) {

                    rejectAndClose(
                            "Thông điệp JSON không hợp lệ",
                            writerThread
                    );

                    break;
                }

                try {
                    router.handle(this, request);

                } catch (RuntimeException e) {

                    LOGGER.log(
                            Level.WARNING,
                            "Lỗi xử lý yêu cầu của phiên: " + sessionId,
                            e
                    );

                    send(Protocol.error(
                            request.requestId(),
                            "SERVER_ERROR",
                            "Server không thể xử lý yêu cầu"
                    ));
                }
            }

        } catch (IOException | RuntimeException e) {

            if (!closing.get()) {
                LOGGER.log(
                        Level.WARNING,
                        "Lỗi kết nối của phiên: " + sessionId,
                        e
                );
            }

        } finally {

            closeConnection();

            if (writerThread != null) {
                writerThread.interrupt();
                awaitWriter(writerThread);
            }

            queue.clear();

            try {
                router.disconnect(this);

            } finally {
                LOGGER.info("Client disconnected: " + sessionId);
            }
        }
    }

    private String readBoundedLine(BufferedReader reader)
            throws IOException {

        StringBuilder line = new StringBuilder(256);

        int character;

        while ((character = reader.read()) != -1) {

            if (skipLineFeed) {
                skipLineFeed = false;

                if (character == '\n') {
                    continue;
                }
            }

            if (character == '\n') {
                return line.toString();
            }

            if (character == '\r') {
                skipLineFeed = true;
                return line.toString();
            }

            if (line.length() >= MAX_LINE_LENGTH) {
                throw new LineTooLongException();
            }

            line.append((char) character);
        }

        return line.isEmpty() ? null : line.toString();
    }

    private void writeLoop(BufferedWriter writer) {

        try (writer) {

            while (!closing.get()) {

                Outbound outbound = queue.take();

                writer.write(Protocol.encode(outbound.message()));
                writer.write("\n");
                writer.flush();

                logSentResponse(outbound.message());

                if (outbound.closeAfterWrite()) {
                    break;
                }
            }

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();

        } catch (IOException | RuntimeException e) {
            if (!closing.get()) {
                LOGGER.log(
                        Level.WARNING,
                        "Lỗi gửi dữ liệu của phiên: " + sessionId,
                        e
                );
            }

        } finally {
            closeConnection();
        }
    }

    private void logSentResponse(WireMessage response) {

        switch (response.type()) {
            case "JOIN_OK", "LEAVE_OK" -> LOGGER.log(
                    Level.INFO,
                    "{0}: phiên={1}, nickname={2}, roomId={3}",
                    new Object[]{
                        response.type(),
                        sessionId,
                        nickname,
                        response.data().get("roomId").getAsLong()
                    }
            );

            case "ERROR" -> {
                String code = response.data()
                        .get("code").getAsString();

                Level level = "SERVER_ERROR".equals(code)
                        || "STORAGE_ERROR".equals(code)
                        ? Level.WARNING : Level.INFO;

                LOGGER.log(
                        level,
                        "Đã trả ERROR: phiên={0}, mã={1}",
                        new Object[]{sessionId, code}
                );
            }

            default -> {
                // Không ghi log nội dung tin nhắn và lịch sử.
            }
        }
    }

    private void rejectAndClose(String message, Thread writerThread) {

        LOGGER.warning(
                "Từ chối thông điệp của phiên "
                + sessionId + ": " + message
        );

        boolean queued = enqueue(
                Protocol.error(null, "BAD_REQUEST", message),
                true
        );

        if (queued) {
            awaitWriter(writerThread);
        }

        closeConnection();
    }

    private void awaitWriter(Thread writerThread) {

        try {
            writerThread.join(1000);

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    void closeConnection() {

        if (closing.compareAndSet(false, true)) {

            try {
                socket.close();

            } catch (IOException ex) {
                LOGGER.log(
                        Level.WARNING,
                        "Không thể đóng Socket của phiên: " + sessionId,
                        ex
                );
            }
        }
    }
}
