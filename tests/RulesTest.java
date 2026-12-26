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

    public static void main(String[] args) throws Exception {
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
        System.out.println("PASS - version, order, instance identity, original list and fallback cases");
    }
}
