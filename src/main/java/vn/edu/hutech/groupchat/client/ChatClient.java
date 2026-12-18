package vn.edu.hutech.groupchat.client;

import java.io.IOException;
import java.util.function.Consumer;
import vn.edu.hutech.groupchat.common.WireMessage;

public class ChatClient implements AutoCloseable {

    public void connect(String host, int port,
                        Consumer<WireMessage> onMessage,
                        Consumer<String> onDisconnect)
            throws IOException {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    public boolean send(WireMessage message) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    public boolean isConnected() {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    @Override
    public void close() {
        throw new UnsupportedOperationException("Not implemented yet");
    }
}
