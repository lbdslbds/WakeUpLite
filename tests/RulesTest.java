package dev.local.wakeuplite;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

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

    static class Monitor {
        public boolean onCreate() { return true; }
        public void event(String name, Object[] fields) {}
        public static void start(int mode, boolean flag) {}
    }

    private static String descriptor(String type) {
        return switch (type) {
            case "boolean" -> "Z";
            case "int" -> "I";
            default -> (type.startsWith("[") ? type : "L" + type + ";").replace('.', '/');
        };
    }

    private static void telemetry() throws Exception {
        ClassLoader loader = Monitor.class.getClassLoader();
        String monitor = Monitor.class.getName();
        Telemetry.resolve(loader, Telemetry.Kind.PROVIDER, monitor, "onCreate");
        Telemetry.resolve(loader, Telemetry.Kind.INSTANCE, monitor, "event", "java.lang.String", "[Ljava.lang.Object;");
        Telemetry.resolve(loader, Telemetry.Kind.STATIC, monitor, "start", "int", "boolean");
        for (String name : new String[]{"onCreate", "start"}) {
            try {
                String[] types = name.equals("start") ? new String[]{"int", "boolean"} : new String[0];
                Telemetry.resolve(loader, Telemetry.Kind.INSTANCE, monitor, name, types);
                throw new AssertionError("Accepted incompatible method " + name);
            } catch (NoSuchMethodException expected) {}
        }

        Set<String> missing = new HashSet<>(Files.readAllLines(Path.of("tests/telemetry.txt")));
        if (missing.size() != 33) throw new AssertionError(missing);
        Telemetry.register((kind, owner, name, parameters) -> {
            String args = String.join("", Arrays.stream(parameters).map(RulesTest::descriptor).toList());
            boolean provider = kind == Telemetry.Kind.PROVIDER;
            String row = (kind == Telemetry.Kind.STATIC ? "static " : "instance ") + descriptor(owner)
                    + " " + name + " (" + args + ")" + (provider ? "Z" : "V");
            Object result = new Telemetry.Block(name, kind).result;
            if (!missing.remove(row) || result != (provider ? Boolean.TRUE : null)) throw new AssertionError(row);
            return true;
        });
        if (!missing.isEmpty()) throw new AssertionError(missing);

        // Simulate incompatible event sinks. Keep their initializers and still install other groups.
        Set<String> visited = new HashSet<>();
        Telemetry.register((kind, owner, name, parameters) -> {
            visited.add(owner + "." + name);
            return !Set.of("OooOO0", "OooOO0o", "onEvent2").contains(name);
        });
        if (visited.contains("com.zybang.nlog.core.NLog.Oooo0OO")
                || visited.contains("o0OOoOO.o00oO0o.OooO00o")
                || visited.contains(Rules.PKG + ".log.OooO0O0.OooO0O0")
                || visited.contains("com.huawei.hms.utils.HMSBIInitializer.initBI")
                || !visited.contains("com.tencent.rmonitor.launch.AppLaunchMonitorInstaller.onCreate")
                || !visited.contains("com.baidu.mobstat.forbes.StatService.start")) throw new AssertionError(visited);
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
        if (Runtime.version().feature() != 27) throw new AssertionError("Tests require JDK 27");
        splashCallbacks();
        telemetry();
        if (!Rules.matches("6.9.2", 582) || Rules.matches("6.9.2", 581)
                || Rules.matches("6.9.2", (1L << 32) + 582)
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
        System.out.println("PASS - version, tabs, ads, 33 telemetry signatures, returns and queue safeguards");
    }
}
