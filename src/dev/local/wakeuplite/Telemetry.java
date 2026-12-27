package dev.local.wakeuplite;

import android.app.Application;
import android.util.Log;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.error.XposedFrameworkError;

/** Optional telemetry in WakeUp 6.9.2 (582). Only the launch provider returns a value. */
public final class Telemetry {
    private static final String CONTEXT = "android.content.Context";
    private static final String APP = "android.app.Application";
    private static final String STRING = "java.lang.String";
    private static final String OBJECTS = "[Ljava.lang.Object;";
    private static final String MAP = "java.util.Map";
    private static final String CONFIG = "o0oo0o0O.o00000";
    private static final String NLOG = "com.zybang.nlog.core.NLog";
    private static final String LIFECYCLE = "oO0000oo.OooOO0O";
    private static final String TRACKER = "com.zybang.doraemon.tracker.ZybTracker";
    private static final String EVENT = "o0oooOoO.oO00Oo00";
    private static final String RLOG = "o0ooO0o.o00000O0";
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

    static void register(Registrar hooks) {
        // Without its initializer NLog buffers commands indefinitely. Block that queue first.
        boolean queue = hooks.add(Kind.INSTANCE, NLOG, "OooOO0", STRING, OBJECTS);
        hooks.add(Kind.INSTANCE, TRACKER, "OooO0o", EVENT);
        hooks.add(Kind.INSTANCE, TRACKER, "OooO0oO", EVENT, "boolean");
        hooks.add(Kind.INSTANCE, "o0OOoOO.o00oO0o", "OooO0O0", APP); // page observer
        if (queue) {
            hooks.add(Kind.INSTANCE, "o0OOoOO.o00oO0o", "OooO00o");
            hooks.add(Kind.STATIC, "o00.OooO", "OooO0Oo", APP, CONFIG, STRING);
            hooks.add(Kind.INSTANCE, LIFECYCLE, "OooOOoo", CONTEXT, CONFIG, STRING);
            // Pause and resume can each trigger lazy initialization.
            hooks.add(Kind.INSTANCE, LIFECYCLE, "OoooOoO", CONTEXT, "java.lang.Object");
            hooks.add(Kind.INSTANCE, LIFECYCLE, "Ooooo0o", CONTEXT, "java.lang.Object");
            hooks.add(Kind.INSTANCE, NLOG, "Oooo0OO", CONTEXT, CONFIG, OBJECTS);
            hooks.add(Kind.INSTANCE, TRACKER, "OooOOoo", APP, CONFIG);
        }

        // Only the exposure reports and WEB_ACTION_STAT observer. Preserve experiments and WebViews.
        hooks.add(Kind.INSTANCE, "o0O00Oo.OooO", "OooO00o", STRING);
        hooks.add(Kind.INSTANCE, "o0O00Oo.OooO", "OooO0O0", STRING, STRING);
        hooks.add(Kind.INSTANCE, "o0O00Oo.OooO", "OooO0OO", STRING, STRING, STRING, STRING, STRING);
        hooks.add(Kind.INSTANCE, WEB, "OooO0OO", WEB + "$OooO0OO");

        // Both first-event dispatch and flush can construct the RLog worker.
        boolean dispatch = hooks.add(Kind.STATIC, RLOG, "OooOO0o", "com.zuoyebang.rlog.logger.BaseEvent");
        boolean flush = hooks.add(Kind.STATIC, RLOG, "OooO0o");
        if (dispatch && flush) {
            hooks.add(Kind.INSTANCE, Rules.PKG + ".log.OooO0O0", "OooO0O0", CONTEXT);
        }

        // Preserve the provider's normal return and the app's non-null monitoring facade.
        hooks.add(Kind.PROVIDER, "com.tencent.rmonitor.launch.AppLaunchMonitorInstaller", "onCreate");
        hooks.add(Kind.STATIC, "o0OOoOo.o0ooOOo", "OooO00o", CONTEXT);
        hooks.add(Kind.INSTANCE, "o0o0O0o.OooOo", "addTag", STRING);
        hooks.add(Kind.INSTANCE, "o0o0O0o.OooOo", "reportAppFullLaunch");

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
        if (installed.get() || !Rules.supported(app) || !installed.compareAndSet(false, true)) return;
        ClassLoader loader = app.getClassLoader();
        int[] count = {0, 0};
        register((kind, owner, name, parameters) -> {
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
