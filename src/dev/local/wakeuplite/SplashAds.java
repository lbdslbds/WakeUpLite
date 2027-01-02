package dev.local.wakeuplite;

import android.app.Application;
import android.util.Log;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.error.XposedFrameworkError;

/** Install after attachBaseContext, before the startup providers. */
public final class SplashAds {
    private static final String FAST = "com.homework.fastad.";
    private static final String INIT_CALLBACK = FAST + "util.OooO00o";
    private static final AtomicBoolean installed = new AtomicBoolean();

    public interface Installer {
        void intercept(Method target, Block block);
    }

    enum Action {
        SKIP, RETURN_TRUE, RETURN_FALSE, DISMISS, FAIL_INIT, FAIL_LOAD
    }

    /** Never report a successful load. Finish a waiting caller through its own callback. */
    public static final class Block {
        public final int argument;
        private final String label;
        private final Action action;
        private final Method callback;
        private boolean logged;

        Block(String label, Action action, Method callback) {
            this.label = label;
            this.action = action;
            this.callback = callback;
            this.argument = action == Action.DISMISS ? 2 : action == Action.FAIL_INIT ? 0 : -1;
        }

        public Object handle(Object receiverOrArgument) {
            if (!logged) {
                logged = true;
                Log.i(Rules.TAG, "已拦截 " + label);
            }
            try {
                return respond(receiverOrArgument);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                // Do not run an SDK initializer after a callback has already been attempted.
                Log.w(Rules.TAG, label + " 回调异常 (" + e.getClass().getSimpleName() + ")");
                return null;
            }
        }

        Object respond(Object receiverOrArgument) throws ReflectiveOperationException {
            if (action == Action.RETURN_TRUE) return Boolean.TRUE;
            if (action == Action.RETURN_FALSE) return Boolean.FALSE;
            if (callback != null && receiverOrArgument != null) {
                if (action == Action.DISMISS) callback.invoke(receiverOrArgument);
                else callback.invoke(receiverOrArgument, -1, "Ad request disabled");
            }
            return null;
        }
    }

    public static void install(Application app, Installer installer) {
        if (installed.get() || !Rules.supports(app) || !installed.compareAndSet(false, true)) return;
        SplashAds hooks = new SplashAds(app.getClassLoader(), installer);
        register(hooks::add);
        Log.i(Rules.TAG, "开屏规则已注册 " + hooks.registered + "/" + hooks.attempted);
    }

    private final ClassLoader loader;
    private final Installer installer;
    private int registered, attempted;

    private SplashAds(ClassLoader loader, Installer installer) {
        this.loader = loader;
        this.installer = installer;
    }

    interface Registrar {
        void add(String owner, String name, Action action, boolean isStatic, String... parameters);

        default void manager(String name, String method) {
            add("com.fastad." + name, method, Action.FAIL_INIT, true, INIT_CALLBACK);
        }
    }

    static void register(Registrar hooks) {
        String gates = "o0Ooo0oo.o00O0000";
        String bridge = "o0Ooo0oO.o000OO00";
        String listener = "o0Ooo0oo.o00O000";

        // Only these providers do ad startup work. Preserve their original boolean results.
        hooks.add(FAST + "init.FastAdPreferencePreloadProvider", "onCreate", Action.RETURN_TRUE, false);
        hooks.add("com.byazt.om.MainServerManager", "onCreate", Action.RETURN_FALSE, false);

        // Both launch paths have a normal no-ad branch. Leave Activity lifecycle and routing intact.
        hooks.add(gates, "OooO0Oo", Action.RETURN_FALSE, true); // coldSplash
        hooks.add(gates, "OooO00o", Action.RETURN_FALSE, true); // hotSplash
        for (String method : new String[]{"OooO0Oo", "OooO0OO"}) {
            hooks.add(bridge, method, Action.DISMISS, true,
                    "android.app.Activity", "androidx.lifecycle.Lifecycle", listener);
        }

        // Suppress host bootstrap, FastAd initialization and its configuration fetch.
        hooks.add(bridge, "OooO0o0", Action.SKIP, true, "android.app.Application",
                "java.lang.String", "java.lang.String", "java.lang.String");
        hooks.add("o0OO0ooO.o0OoOo0", "OooOo00", Action.SKIP, false);
        // The delayed fill launches the exposeBoostRequest coroutine on FastSplashSpot.
        hooks.add(FAST + "splash.FastSplashSpot", "OoooooO", Action.SKIP, false);
        hooks.add("o0OOOo00.OooOo", "OooO0O0", Action.SKIP, true, FAST + "strategy.OooOO0O");
        hooks.add(FAST + "strategy.FastAdStrategyConfig", "OooOoO0", Action.SKIP, false);
        hooks.add(FAST + "strategy.OooOOO0", "OooO0Oo",
                Action.SKIP, false, FAST + "model.CodePos");

        hooks.manager("baidu.FastAdBDManager", "initBaiduSDK");
        hooks.manager("csj.FastAdCsjManager", "initCsjSDK");
        hooks.manager("hc.FastAdHcManager", "initHcSDK");
        hooks.manager("ylh.FastAdYlhManager", "initYlhSDK");
        hooks.manager("youku.FastAdYkManager", "initYoukuSDK");
        // In 7.0.0 OooOooo still exists but shows an already loaded ad.
        for (String adapter : new String[]{
                "api.ApiSplashAdapter", "baidu.BDSplashAdapter", "baidu.BDHalfSplashAdapter",
                "csj.CsjSplashAdapter", "csj.CsjHalfSplashAdapter", "hc.HcSplashAdapter",
                "ylh.YlhSplashAdapter", "ylh.YlhHalfSplashAdapter", "youku.YkSplashAdapter"}) {
            hooks.add("com.fastad." + adapter, "OooOoo", Action.FAIL_LOAD, false);
        }
    }

    // Resolve each target independently; an incompatible channel must not disable the others.
    private void add(String owner, String name, Action action, boolean isStatic, String... parameters) {
        attempted++;
        String label = owner.substring(owner.lastIndexOf('.') + 1) + "." + name;
        try {
            Class<?> klass = Rules.type(loader, owner);
            Class<?>[] types = new Class<?>[parameters.length];
            for (int i = 0; i < types.length; i++) {
                types[i] = Rules.type(loader, parameters[i]);
            }
            boolean flag = action == Action.RETURN_TRUE || action == Action.RETURN_FALSE;
            Method target = Rules.method(klass, name, flag ? boolean.class : void.class, types);
            if (Modifier.isStatic(target.getModifiers()) != isStatic || Modifier.isAbstract(target.getModifiers())) {
                throw new NoSuchMethodException(label);
            }
            Method callback = null;
            if (action == Action.DISMISS) {
                callback = Rules.method(types[2], "OooO0OO", void.class);
            } else if (action == Action.FAIL_INIT) {
                callback = Rules.method(types[0], "fail", void.class, int.class, String.class);
            } else if (action == Action.FAIL_LOAD) {
                Class<?> parent = Rules.type(loader, "o0OOOOoO.oo000o");
                if (!parent.isAssignableFrom(klass)) throw new NoSuchMethodException(label);
                callback = Rules.method(parent, "o000oOoO", void.class, int.class, String.class);
            }
            installer.intercept(target, new Block(label, action, callback));
            registered++;
        } catch (Exception | LinkageError | XposedFrameworkError e) {
            Log.w(Rules.TAG, "跳过开屏规则 " + label + " (" + e.getClass().getSimpleName() + ")");
        }
    }
}
