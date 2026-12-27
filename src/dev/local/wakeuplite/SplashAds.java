package dev.local.wakeuplite;

import android.app.Application;
import android.util.Log;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.error.XposedFrameworkError;

/** WakeUp 6.9.2 (582) only. Install after attachBaseContext, before the startup providers. */
public final class SplashAds {
    private static final String GATES = "o0OOo0oO.o000000O";
    private static final String BRIDGE = "o0OOo0o.o000oOoO";
    private static final String LISTENER = "o0OOo0oO.o00000O";
    private static final String FAST = "com.homework.fastad.";
    private static final String BOOST = FAST + "splash.tool.SplashBoostUtil";
    private static final String INIT_CALLBACK = FAST + "util.OooO00o";
    private static final String ADAPTER = "o0O0OO0O.Oooo000";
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
        if (installed.get() || !Rules.supported(app) || !installed.compareAndSet(false, true)) return;
        SplashAds hooks = new SplashAds(app.getClassLoader(), installer);
        hooks.register();
        Log.i(Rules.TAG, "开屏规则已注册 " + hooks.registered + "/" + hooks.attempted);
    }

    private final ClassLoader loader;
    private final Installer installer;
    private int registered, attempted;

    private SplashAds(ClassLoader loader, Installer installer) {
        this.loader = loader;
        this.installer = installer;
    }

    private void register() {
        // Only these providers do ad startup work. Preserve their original boolean results.
        add(FAST + "init.FastAdPreferencePreloadProvider", "onCreate", Action.RETURN_TRUE, false);
        add("com.byazt.om.MainServerManager", "onCreate", Action.RETURN_FALSE, false);
        add("com.kwad.sdk.api.proxy.app.AdSdkFileProvider", "onCreate", Action.RETURN_TRUE, false);

        // Both launch paths have a normal no-ad branch. Leave Activity lifecycle and routing intact.
        add(GATES, "OooO0Oo", Action.RETURN_FALSE, true); // coldSplash
        add(GATES, "OooO00o", Action.RETURN_FALSE, true); // hotSplash
        for (String method : new String[]{"OooO0Oo", "OooO0OO"}) {
            add(BRIDGE, method, Action.DISMISS, true,
                    "android.app.Activity", "androidx.lifecycle.Lifecycle", LISTENER);
        }

        // Suppress host bootstrap, FastAd initialization and its configuration fetch.
        add(BRIDGE, "OooO0o0", Action.SKIP, true, "android.app.Application", "java.lang.String",
                "boolean", "java.lang.String", "java.lang.String");
        add("o0O00o0O.OooO0o", "OooOOo", Action.SKIP, false);
        add(FAST + "strategy.FastAdStrategyConfig", "OooOoO0", Action.SKIP, false);
        // Cached API fill, timeout fallback and ad creative preload. Never hook Glide globally.
        add(BOOST, "OooO00o", Action.SKIP, true, "java.lang.String", "boolean");
        add(BOOST, "OooO0Oo", Action.SKIP, true, FAST + "strategy.OooOO0O");
        add(FAST + "strategy.OooOOO0", "OooO0o", Action.SKIP, false, FAST + "model.CodePos");

        manager("baidu.FastAdBDManager", "initBaiduSDK");
        manager("csj.FastAdCsjManager", "initCsjSDK");
        manager("hc.FastAdHcManager", "initHcSDK");
        manager("ks.FastAdKsManager", "initKsSdk");
        manager("ylh.FastAdYlhManager", "initYlhSDK");
        manager("youku.FastAdYkManager", "initYoukuSDK");
        for (String adapter : new String[]{
                "api.ApiSplashAdapter", "baidu.BDSplashAdapter", "baidu.BDHalfSplashAdapter",
                "csj.CsjSplashAdapter", "csj.CsjHalfSplashAdapter", "hc.HcSplashAdapter",
                "ks.KsSplashAdapter", "ks.KsHalfSplashAdapter", "ylh.YlhSplashAdapter",
                "ylh.YlhHalfSplashAdapter", "youku.YkSplashAdapter"}) {
            add("com.fastad." + adapter, "OooOooo", Action.FAIL_LOAD, false);
        }
    }

    private void manager(String name, String method) {
        add("com.fastad." + name, method, Action.FAIL_INIT, true, INIT_CALLBACK);
    }

    // Resolve each target independently; an incompatible channel must not disable the others.
    private void add(String owner, String name, Action action, boolean isStatic, String... parameters) {
        attempted++;
        String label = owner.substring(owner.lastIndexOf('.') + 1) + "." + name;
        try {
            Class<?> klass = Rules.type(loader, owner);
            Class<?>[] types = new Class<?>[parameters.length];
            for (int i = 0; i < types.length; i++) {
                types[i] = "boolean".equals(parameters[i]) ? boolean.class : Rules.type(loader, parameters[i]);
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
                Class<?> parent = Rules.type(loader, ADAPTER);
                if (!parent.isAssignableFrom(klass)) throw new NoSuchMethodException(label);
                callback = Rules.method(parent, "OoooOOo", void.class, int.class, String.class);
            }
            installer.intercept(target, new Block(label, action, callback));
            registered++;
        } catch (Exception | LinkageError | XposedFrameworkError e) {
            Log.w(Rules.TAG, "跳过开屏规则 " + label + " (" + e.getClass().getSimpleName() + ")");
        }
    }
}
