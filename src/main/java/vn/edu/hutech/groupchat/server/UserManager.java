package vn.edu.hutech.groupchat.server;

import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

public class UserManager {

    private final ConcurrentHashMap<String, ClientSession> users =
            new ConcurrentHashMap<>();

    static String normalizeNickname(String rawNickname) {

        if (rawNickname == null) {
            return null;
        }

        String nickname = rawNickname.trim();

        if (nickname.isEmpty()
                || nickname.length() > 24
                || nickname.chars().anyMatch(Character::isISOControl)) {
            return null;
        }

        return nickname;
    }

    boolean register(String nickname, ClientSession session) {

        String normalized = normalizeNickname(nickname);

        if (normalized == null || session == null) {
            return false;
        }

        String key = normalized.toLowerCase(Locale.ROOT);

        return users.putIfAbsent(key, session) == null;
    }

    boolean remove(String nickname, ClientSession session) {

        String normalized = normalizeNickname(nickname);

        if (normalized == null || session == null) {
            return false;
        }

        String key = normalized.toLowerCase(Locale.ROOT);

        return users.remove(key, session);
    }
}