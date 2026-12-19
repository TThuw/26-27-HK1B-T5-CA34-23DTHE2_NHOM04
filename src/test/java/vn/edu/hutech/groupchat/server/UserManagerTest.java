package vn.edu.hutech.groupchat.server;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import vn.edu.hutech.groupchat.common.WireMessage;

import static org.junit.jupiter.api.Assertions.*;

class UserManagerTest {

    private record FakeSession(String sessionId)
            implements ClientSession {

        @Override
        public String nickname() {
            return null;
        }

        @Override
        public boolean send(WireMessage message) {
            throw new AssertionError("Not used in this test");
        }
    }

    @Test
    void validatesAndNormalizesNickname() {

        assertEquals("Thư",
                UserManager.normalizeNickname("  Thư  "));

        assertNull(UserManager.normalizeNickname(null));
        assertNull(UserManager.normalizeNickname("   "));
        assertNull(UserManager.normalizeNickname("a".repeat(25)));
        assertNull(UserManager.normalizeNickname("A\nB"));
    }

    @Test
    void rejectsDuplicateNicknameIgnoringCase() {

        UserManager users = new UserManager();

        assertTrue(users.register("Alice",
                new FakeSession("session-1")));

        assertFalse(users.register("ALICE",
                new FakeSession("session-2")));
    }

    @Test
    void onlyCorrectSessionCanRemoveNickname() {

        UserManager users = new UserManager();

        ClientSession first = new FakeSession("session-1");
        ClientSession second = new FakeSession("session-2");

        assertTrue(users.register("Alice", first));

        assertFalse(users.remove("ALICE", second));
        assertFalse(users.register("Alice", second));

        assertTrue(users.remove("Alice", first));

        assertTrue(users.register("ALICE", second));
    }

    @Test
    void concurrentRegistrationAllowsOnlyOneSession()
            throws Exception {

        UserManager users = new UserManager();
        CountDownLatch start = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {

            var first = executor.submit(() -> {
                start.await();
                return users.register(
                        "Alice", new FakeSession("session-1")
                );
            });

            var second = executor.submit(() -> {
                start.await();
                return users.register(
                        "ALICE", new FakeSession("session-2")
                );
            });

            start.countDown();

            boolean result1 = first.get(5, TimeUnit.SECONDS);
            boolean result2 = second.get(5, TimeUnit.SECONDS);

            assertTrue(result1 ^ result2);
        }
    }
}