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

    private static Set<String> targets(String file, Rules.Version version, int count) throws Exception {
        Set<String> expected = new HashSet<>();
        for (String row : Files.readAllLines(Path.of("tests", file))) {
            String[] parts = row.split(" ", 2);
            if ((parts[0].equals("*") || parts[0].equals(version.name)) && !expected.add(parts[1])) {
                throw new AssertionError("Duplicate target " + row);
            }
        }
        if (expected.size() != count) throw new AssertionError(version + " " + file + " " + expected);
        return expected;
    }

    private static String signature(boolean isStatic, String owner, String name, String[] parameters, boolean flag) {
        String args = String.join("", Arrays.stream(parameters).map(RulesTest::descriptor).toList());
        return (isStatic ? "static " : "instance ") + descriptor(owner) + " " + name
                + " (" + args + ")" + (flag ? "Z" : "V");
    }

    private static void splash(Rules.Version version) throws Exception {
        Set<String> missing = targets("splash.txt", version, version == Rules.Version.V700 ? 26 : 30);
        SplashAds.register(version, (owner, name, action, isStatic, parameters) -> {
            boolean flag = action == SplashAds.Action.RETURN_TRUE || action == SplashAds.Action.RETURN_FALSE;
            String row = action + " " + signature(isStatic, owner, name, parameters, flag);
            if (!missing.remove(row)) throw new AssertionError(row);
        });
        if (!missing.isEmpty()) throw new AssertionError(missing);
    }

    private static void telemetryResolution() throws Exception {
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
    }

    private static void telemetry(Rules.Version version) throws Exception {
        Set<String> missing = targets("telemetry.txt", version, 33);
        Telemetry.register(version, (kind, owner, name, parameters) -> {
            boolean provider = kind == Telemetry.Kind.PROVIDER;
            String row = signature(kind == Telemetry.Kind.STATIC, owner, name, parameters, provider);
            Object result = new Telemetry.Block(name, kind).result;
            if (!missing.remove(row) || result != (provider ? Boolean.TRUE : null)) throw new AssertionError(row);
            return true;
        });
        if (!missing.isEmpty()) throw new AssertionError(missing);

        // Simulate incompatible event sinks. Keep their initializers and still install other groups.
        Set<String> visited = new HashSet<>();
        Telemetry.register(version, (kind, owner, name, parameters) -> {
            visited.add(owner + "." + name);
            return !Set.of("OooOO0", "OooOO0o", "onEvent2").contains(name);
        });
        if (visited.contains("com.zybang.nlog.core.NLog.Oooo0OO")
                || visited.contains("o0OOoOO.o00oO0o.OooO00o")
                || visited.contains("o0OoooOo.o0OOooO0.OooO00o")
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

    private static void nightColors() {
        float[] matrix = LocalDisplay.nightMatrix();
        for (int i = 0; i < 15; i += 5) {
            float black = matrix[i + 4];
            float white = black + 255 * (matrix[i] + matrix[i + 1] + matrix[i + 2]);
            if (black < 220 || black > 255 || white < 0 || white > 32 || matrix[i + 3] != 0) {
                throw new AssertionError("Night display contrast");
            }
            // A saturated red, green or blue course marker must keep its dominant channel.
            for (int channel = 0; channel < 3; channel++) {
                if ((matrix[i + channel] > 0) != (i / 5 == channel)) throw new AssertionError("Course color");
            }
        }
        if (!Arrays.equals(Arrays.copyOfRange(matrix, 15, 20), new float[]{0, 0, 0, 1, 0})) {
            throw new AssertionError("Alpha must be preserved");
        }
    }

    public static void main(String[] args) throws Exception {
        if (Runtime.version().feature() != 27) throw new AssertionError("Tests require JDK 27");
        splashCallbacks();
        telemetryResolution();
        for (Rules.Version version : Rules.Version.values()) {
            splash(version);
            telemetry(version);
        }
        nightColors();
        if (!Rules.matches("6.9.2", 582) || Rules.matches("6.9.2", 581)
                || Rules.matches("6.9.2", (1L << 32) + 582)
                || Rules.matches("6.9.3", 582) || Rules.matches(null, 582)
                || !Rules.matches("7.0.0", 590) || Rules.matches("7.0.0", (1L << 32) + 590)
                || Rules.matches("7.0.0", 582) || Rules.matches("6.9.2", 590)
                || Rules.matches("7.0.0", 591) || Rules.matches("7.0.1", 590)
                || Rules.matches(null, 590)) throw new AssertionError();
        Rules.Version current = Rules.Version.from("7.0.0", 590);
        if (current != Rules.Version.V700 || !"o0000OoO".equals(current.warmup)
                || !"o0o0OoO.o000OO".equals(current.login)) throw new AssertionError();
        // WakeUp 7.0.0-only VIP unlock rule ids and local identity constants.
        if (Rules.VIP_CHECK != 6 || Rules.VIP_USER != 7 || Rules.VIP_LOGIN != 8 || Rules.VIP_CARD != 9
                || VipUnlock.END_SECONDS * 1000L <= System.currentTimeMillis()
                || !"10001".equals(VipUnlock.LOCAL_UID)) throw new AssertionError();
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
        System.out.println("PASS - 6.9.2 and 7.0.0, tabs, night colors, 30/26 splash and 33 telemetry targets, VIP rule ids, callbacks and queue safeguards");
    }
}
