package vn.edu.hutech.groupchat.server;

import vn.edu.hutech.groupchat.common.WireMessage;

public class ClientHandler implements Runnable, ClientSession {

    @Override
    public String sessionId() {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    @Override
    public String nickname() {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    @Override
    public boolean send(WireMessage message) {
        throw new UnsupportedOperationException("Not implemented yet");
    }

    @Override
    public void run() {
        throw new UnsupportedOperationException("Not implemented yet");
    }
}
