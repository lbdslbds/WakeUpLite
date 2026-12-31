package dev.local.wakeuplite;

import android.app.Application;
import android.util.Log;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.error.XposedFrameworkError;

/** Optional WakeUp telemetry. Only the launch provider returns a value. */
public final class Telemetry {
    private static final String CONTEXT = "android.content.Context";
    private static final String APP = "android.app.Application";
    private static final String STRING = "java.lang.String";
    private static final String OBJECTS = "[Ljava.lang.Object;";
    private static final String MAP = "java.util.Map";
    private static final String NLOG = "com.zybang.nlog.core.NLog";
    private static final String TRACKER = "com.zybang.doraemon.tracker.ZybTracker";
    private static final String HMS = "com.huawei.hms.support.hianalytics.HiAnalyticsUtils";
    private static final String BI = "com.huawei.hms.utils.HMSBIInitializer";
    private static final String BAIDU = "com.baidu.mobstat.forbes.StatService";
    private static final String WEB = "com.zuoyebang.hybrid.stat.HybridStateObserverManager";
    private static final AtomicBoolean installed = new AtomicBoolean();

    public interface Installer {
        void intercept(Method target, Block block);
    }

    enum Kind { INSTANCE, STATIC, PROVIDER }

    public static final class Block {
        private final String label;
        final Object result;
        private boolean logged;

        Block(String label, Kind kind) {
            this.label = label;
            result = kind == Kind.PROVIDER ? Boolean.TRUE : null;
        }

        public Object handle() {
            if (!logged) {
                logged = true;
                Log.i(Rules.TAG, "已拦截统计 " + label);
            }
            return result;
        }
    }

    interface Registrar {
        boolean add(Kind kind, String owner, String name, String... parameters);
    }

    static void register(Rules.Version version, Registrar hooks) {
        boolean v700 = version == Rules.Version.V700;
        String config = v700 ? "oO000oOo.o0000" : "o0oo0o0O.o00000";
        String event = v700 ? "oO00o00.OooO00o" : "o0oooOoO.oO00Oo00";
        String observer = v700 ? "o0OoooOo.o0OOooO0" : "o0OOoOO.o00oO0o";
        String bootstrap = v700 ? "o00OooOo.o000oOoO" : "o00.OooO";
        String lifecycle = v700 ? "oO0OOO0O.OooO0O0" : "oO0000oo.OooOO0O";

        // Without its initializer NLog buffers commands indefinitely. Block that queue first.
        boolean queue = hooks.add(Kind.INSTANCE, NLOG, "OooOO0", STRING, OBJECTS);
        hooks.add(Kind.INSTANCE, TRACKER, "OooO0o", event);
        hooks.add(Kind.INSTANCE, TRACKER, "OooO0oO", event, "boolean");
        hooks.add(Kind.INSTANCE, observer, "OooO0O0", APP);
        if (queue) {
            hooks.add(Kind.INSTANCE, observer, "OooO00o");
            hooks.add(Kind.STATIC, bootstrap, "OooO0Oo", APP, config, STRING);
            hooks.add(Kind.INSTANCE, lifecycle, "OooOOoo", CONTEXT, config, STRING);
            // Pause and resume can each trigger lazy initialization.
            hooks.add(Kind.INSTANCE, lifecycle, "OoooOoO", CONTEXT, "java.lang.Object");
            hooks.add(Kind.INSTANCE, lifecycle, "Ooooo0o", CONTEXT, "java.lang.Object");
            hooks.add(Kind.INSTANCE, NLOG, "Oooo0OO", CONTEXT, config, OBJECTS);
            hooks.add(Kind.INSTANCE, TRACKER, "OooOOoo", APP, config);
        }

        // Only the exposure reports and WEB_ACTION_STAT observer. Preserve experiments and WebViews.
        String exposure = v700 ? "o0OO0oO.OooO0OO" : "o0O00Oo.OooO";
        hooks.add(Kind.INSTANCE, exposure, "OooO00o", STRING);
        hooks.add(Kind.INSTANCE, exposure, "OooO0O0", STRING, STRING);
        hooks.add(Kind.INSTANCE, exposure, "OooO0OO", STRING, STRING, STRING, STRING, STRING);
        hooks.add(Kind.INSTANCE, WEB, "OooO0OO", WEB + "$OooO0OO");

        // Both first-event dispatch and flush can construct the RLog worker.
        String rlog = v700 ? "oO00OOO.OooO" : "o0ooO0o.o00000O0";
        boolean dispatch = hooks.add(Kind.STATIC, rlog, "OooOO0o", "com.zuoyebang.rlog.logger.BaseEvent");
        boolean flush = hooks.add(Kind.STATIC, rlog, "OooO0o");
        if (dispatch && flush) {
            hooks.add(Kind.INSTANCE, Rules.PKG + ".log.OooO0O0", "OooO0O0", CONTEXT);
        }

        // Preserve the provider's normal return and the app's non-null monitoring facade.
        hooks.add(Kind.PROVIDER, "com.tencent.rmonitor.launch.AppLaunchMonitorInstaller", "onCreate");
        String monitor = v700 ? "o0ooO0OO.o00O0OOO" : "o0o0O0o.OooOo";
        hooks.add(Kind.STATIC, v700 ? "o0OooooO.o0OO0o00" : "o0OOoOo.o0ooOOo", "OooO00o", CONTEXT);
        hooks.add(Kind.INSTANCE, monitor, "addTag", STRING);
        hooks.add(Kind.INSTANCE, monitor, "reportAppFullLaunch");

        // HMS BI buffers events before startup. Do not touch push token or delivery APIs.
        boolean events = hooks.add(Kind.INSTANCE, HMS, "onEvent", CONTEXT, STRING, MAP);
        events &= hooks.add(Kind.INSTANCE, HMS, "onEvent2", CONTEXT, STRING, STRING);
        for (String name : new String[]{"onNewEvent", "onReport"}) {
            events &= hooks.add(Kind.INSTANCE, HMS, name, CONTEXT, STRING, MAP);
            events &= hooks.add(Kind.INSTANCE, HMS, name, CONTEXT, STRING, MAP, "int");
        }
        if (events) {
            hooks.add(Kind.INSTANCE, BI, "initBI");
            hooks.add(Kind.INSTANCE, BI, "initHaSDK");
        }

        // Bundled in this APK, with no confirmed direct call from WakeUp.
        hooks.add(Kind.STATIC, BAIDU, "start", CONTEXT);
        hooks.add(Kind.STATIC, BAIDU, "autoTrace", CONTEXT);
        hooks.add(Kind.STATIC, BAIDU, "autoTrace", CONTEXT, "boolean", "boolean");
    }

    static Method resolve(ClassLoader loader, Kind kind, String owner, String name, String... parameters)
            throws ReflectiveOperationException {
        Class<?>[] types = new Class<?>[parameters.length];
        for (int i = 0; i < parameters.length; i++) {
            types[i] = switch (parameters[i]) {
                case "boolean" -> boolean.class;
                case "int" -> int.class;
                default -> Rules.type(loader, parameters[i]);
            };
        }
        Method target = Rules.method(Rules.type(loader, owner), name,
                kind == Kind.PROVIDER ? boolean.class : void.class, types);
        int flags = target.getModifiers();
        if (Modifier.isStatic(flags) != (kind == Kind.STATIC) || Modifier.isAbstract(flags)) {
            throw new NoSuchMethodException(owner + "." + name);
        }
        return target;
    }

    public static void install(Application app, Installer installer) {
        if (installed.get()) return;
        Rules.Version version = Rules.version(app);
        if (version == null || !installed.compareAndSet(false, true)) return;
        ClassLoader loader = app.getClassLoader();
        int[] count = {0, 0};
        register(version, (kind, owner, name, parameters) -> {
            count[1]++;
            String label = owner + "." + name;
            try {
                Method target = resolve(loader, kind, owner, name, parameters);
                installer.intercept(target, new Block(label, kind));
                count[0]++;
                return true;
            } catch (Exception | LinkageError | XposedFrameworkError e) {
                Log.w(Rules.TAG, "跳过统计规则 " + label + " (" + e.getClass().getSimpleName() + ")");
                return false;
            }
        });
        Log.i(Rules.TAG, "统计规则已注册 " + count[0] + "/" + count[1]);
    }
}
