package dev.local.wakeuplite;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class RulesTest {
    static class Tab {
        final String key;
        Tab(String key) { this.key = key; }
        public String key() { return key; }
    }

    static class Listener {
        int closed, failed;
        public void close() { closed++; }
        public void fail(int code, String reason) {
            if (code >= 0 || reason.isEmpty()) throw new AssertionError();
            failed++;
        }
    }

    private static void splashCallbacks() throws Exception {
        Listener listener = new Listener();
        for (SplashAds.Action action : SplashAds.Action.values()) {
            Method callback = switch (action) {
                case DISMISS -> Listener.class.getMethod("close");
                case FAIL_LOAD, FAIL_INIT -> Listener.class.getMethod("fail", int.class, String.class);
                default -> null;
            };
            SplashAds.Block block = new SplashAds.Block("test", action, callback);
            int index = switch (action) {
                case DISMISS -> 2;
                case FAIL_INIT -> 0;
                default -> -1;
            };
            Object expected = switch (action) {
                case RETURN_TRUE -> Boolean.TRUE;
                case RETURN_FALSE -> Boolean.FALSE;
                default -> null;
            };
            if (block.argument != index || block.respond(listener) != expected
                    || block.respond(null) != expected) throw new AssertionError(action);
        }
        if (listener.closed != 1 || listener.failed != 2) throw new AssertionError();
    }

    public static void main(String[] args) throws Exception {
        splashCallbacks();
        if (!Rules.matches("6.9.2", 582) || Rules.matches("6.9.2", 581)
                || Rules.matches("6.9.3", 582) || Rules.matches(null, 582)) throw new AssertionError();
        Tab a = new Tab("calendar"), b = new Tab("schedule"), c = new Tab("learn"), d = new Tab("mine");
        Method getter = Tab.class.getDeclaredMethod("key");
        List<Tab> original = Collections.unmodifiableList(Arrays.asList(a, b, c, d));
        Object filtered = Rules.tabs(original, getter);
        if (!Arrays.asList(a, b, d).equals(filtered) || original.size() != 4) throw new AssertionError();
        for (Object value : new Object[] {filtered, null, "unknown", Arrays.asList(b, a, c, d),
                Arrays.asList(a, b, c, c), Arrays.asList(a, b, null, d), Arrays.asList(a, b, "learn", d),
                Arrays.asList(a, b, c, d, d)}) {
            if (Rules.tabs(value, getter) != value) throw new AssertionError();
        }
        System.out.println("PASS - version, tab order, identity, fallback, ad returns and callbacks");
    }
}
