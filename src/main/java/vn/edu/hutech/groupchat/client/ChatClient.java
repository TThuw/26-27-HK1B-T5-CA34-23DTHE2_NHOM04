package vn.edu.hutech.groupchat.client;

import vn.edu.hutech.groupchat.common.Protocol;
import vn.edu.hutech.groupchat.common.WireMessage;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Consumer;

public class ChatClient implements AutoCloseable {

    private Connection current;

    private static class Connection {

        final Socket socket = new Socket();

        final BlockingQueue<WireMessage> queue =
                new LinkedBlockingQueue<>(4096);

        final Consumer<WireMessage> onMessage;
        final Consumer<String> onDisconnect;

        boolean ready;
        Thread writerThread;

        Connection(Consumer<WireMessage> onMessage,
                   Consumer<String> onDisconnect) {

            this.onMessage = onMessage;
            this.onDisconnect = onDisconnect;
        }
    }

    public void connect(
            String host,
            int port,
            Consumer<WireMessage> onMessage,
            Consumer<String> onDisconnect
    ) throws IOException {

        Connection connection;

        synchronized (this) {
            if (current != null) {
                throw new IOException("Client đã có kết nối");
            }

            connection = new Connection(
                    onMessage, onDisconnect
            );

            current = connection;
        }

        try {
            connection.socket.connect(
                    new InetSocketAddress(host, port),
                    5000
            );

            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(
                            connection.socket.getInputStream(),
                            StandardCharsets.UTF_8
                    )
            );

            BufferedWriter writer = new BufferedWriter(
                    new OutputStreamWriter(
                            connection.socket.getOutputStream(),
                            StandardCharsets.UTF_8
                    )
            );

            synchronized (this) {

                if (current != connection) {
                    throw new IOException("Kết nối đã bị hủy");
                }

                connection.ready = true;

                Thread readerThread = new Thread(
                        () -> readLoop(connection, reader),
                        "client-reader"
                );

                connection.writerThread = new Thread(
                        () -> writeLoop(connection, writer),
                        "client-writer"
                );

                readerThread.setDaemon(true);
                connection.writerThread.setDaemon(true);

                readerThread.start();
                connection.writerThread.start();
            }

        } catch (IOException | RuntimeException e) {
            finish(connection, false, null);
            throw e;
        }
    }

    private void readLoop(
            Connection connection,
            BufferedReader reader
    ) {

        String reason = "Server đã đóng kết nối";

        try {
            String line;

            while ((line = reader.readLine()) != null) {

                synchronized (this) {
                    if (current != connection) {
                        return;
                    }
                }

                WireMessage message = Protocol.decode(line);

                connection.onMessage.accept(message);
            }

        } catch (IOException e) {

            reason = "Mất kết nối với Server";

        } catch (RuntimeException e) {

            reason = "Dữ liệu từ Server không hợp lệ";

        } finally {

            finish(connection, true, reason);
        }
    }

    private void writeLoop(
            Connection connection,
            BufferedWriter writer
    ) {

        try {
            while (!Thread.currentThread().isInterrupted()) {

                WireMessage message =
                        connection.queue.take();

                writer.write(Protocol.encode(message));
                writer.write("\n");
                writer.flush();
            }

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();

        } catch (IOException | RuntimeException e) {

            synchronized (this) {
                connection.ready = false;
            }

            closeSocket(connection.socket);
        }
    }

    public synchronized boolean send(WireMessage message) {

        if (message == null || !isConnected()) {
            return false;
        }

        return current.queue.offer(message);
    }

    public synchronized boolean isConnected() {

        return current != null
                && current.ready
                && !current.socket.isClosed();
    }

    private void finish(
            Connection connection,
            boolean unexpected,
            String reason
    ) {

        synchronized (this) {

            if (current != connection) {
                return;
            }

            current = null;
            connection.ready = false;
        }

        closeSocket(connection.socket);

        if (connection.writerThread != null) {
            connection.writerThread.interrupt();
        }

        connection.queue.clear();

        if (unexpected) {
            connection.onDisconnect.accept(reason);
        }
    }

    private void closeSocket(Socket socket) {

        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }

    @Override
    public void close() {

        Connection connection;

        synchronized (this) {
            connection = current;
        }

        if (connection != null) {
            finish(connection, false, null);
        }
    }
}