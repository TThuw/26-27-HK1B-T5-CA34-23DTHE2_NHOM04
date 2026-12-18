package vn.edu.hutech.groupchat.server;

import vn.edu.hutech.groupchat.common.WireMessage;

public interface ClientSession {

    String sessionId();

    String nickname();

    boolean send(WireMessage message);
}