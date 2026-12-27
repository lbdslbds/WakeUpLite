package dev.local.wakeuplite;

import android.app.Activity;
import android.app.Application;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import io.github.libxposed.api.error.XposedFrameworkError;

/** WakeUp 6.9.2 (582), main process only. No account data or preferences are read. */
public final class Rules {
    public static final String PKG = "com.suda.yzune.wakeupschedule";
    static final String TAG = "WakeUpLite";
    private static final String MAIN = PKG + ".tab.pages.main.";
    private static final String PROFILE = PKG + ".profile.pages.main.";
    private static final String FRAGMENT = "androidx.fragment.app.Fragment";
    private static final String CHECK = PKG + ".launch.popup.HomeDialogHelper$initData$2$checkUpdateJob$1";
    private static final String LOGIN = "o0OoOoO0.o0000O0";

    public static final int TABS = 0, UPDATE = 1, WARMUP = 2, PROFILE_UI = 3,
            LOGIN_ACTIVITY = 4, LOGIN_FRAGMENT = 5;
    private static final String[] LABELS = {
            "学习页", "首页更新检查", "号码预登录", "我的页面", "登录入口 A", "登录入口 B"
    };
    private static final boolean[] NOTED = new boolean[LABELS.length];

    private Rules() {}

    public interface Installer {
        void register(Executable target, int rule, Method accessor);
    }

    public static boolean matches(String name, long build) {
        return "6.9.2".equals(name) && build == 582;
    }

    static boolean supported(Application app) {
        if (!PKG.equals(app.getPackageName())) return false;
        try {
            PackageInfo info = app.getPackageManager().getPackageInfo(PKG, PackageManager.PackageInfoFlags.of(0));
            if (matches(info.versionName, info.getLongVersionCode())) return true;
            Log.i(TAG, "版本不匹配，保留原行为");
        } catch (Exception e) {
            Log.w(TAG, "无法读取应用版本，保留原行为");
        }
        return false;
    }

    public static void install(Application app, Installer installer) {
        if (!supported(app)) return;
        int count = 0;
        for (int rule = 0; rule < LABELS.length; rule++) {
            try {
                resolve(app.getClassLoader(), installer, rule);
                count++;
            } catch (Exception | LinkageError | XposedFrameworkError e) {
                warn(rule, e);
            }
        }
        Log.i(TAG, "已注册 " + count + "/" + LABELS.length + " 项，仅限主进程 6.9.2 (582)");
    }

    static Class<?> type(ClassLoader loader, String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }

    static Method method(Class<?> owner, String name, Class<?> result, Class<?>... args)
            throws NoSuchMethodException {
        Method target = owner.getDeclaredMethod(name, args);
        if (target.getReturnType() != result) throw new NoSuchMethodException(name);
        return target;
    }

    static void resolve(ClassLoader loader, Installer hooks, int rule) throws ReflectiveOperationException {
        switch (rule) {
            case TABS:
                Class<?> adapter = type(loader, MAIN + "OooOo");
                Class<?> tab = type(loader, MAIN + "o00Oo0");
                Method key = method(tab, "OooO0O0", String.class);
                key.setAccessible(true);
                hooks.register(adapter.getDeclaredConstructor(
                        type(loader, "androidx.fragment.app.FragmentManager"), List.class), rule, key);
                return;
            case UPDATE:
                // The parent coroutine accepts null as "no update dialog" and continues.
                hooks.register(method(type(loader, CHECK), "invokeSuspend", Object.class, Object.class),
                        rule, null);
                return;
            case WARMUP:
                // Require the coroutine's recorded owner as well as the short obfuscated name.
                Method warm = method(type(loader, MAIN + "ScheduleActivity"), "o0000O00", void.class);
                Class<?> job = type(loader, MAIN + "ScheduleActivity$preOptimizeLogin$1");
                if (!warm.equals(job.getEnclosingMethod())) throw new NoSuchMethodException();
                hooks.register(warm, rule, null);
                return;
            case PROFILE_UI:
                Class<?> profile = type(loader, PROFILE + "ProfileMainFragment");
                Method card = method(profile, "o00Oo0", type(loader, "androidx.compose.ui.platform.ComposeView"));
                card.setAccessible(true);
                hooks.register(method(profile, "onCreateView", View.class,
                        LayoutInflater.class, ViewGroup.class, Bundle.class), rule, card);
                return;
            case LOGIN_ACTIVITY:
                hooks.register(method(type(loader, LOGIN), "OooOO0O", void.class,
                        Activity.class, int.class), rule, null);
                return;
            case LOGIN_FRAGMENT:
                hooks.register(method(type(loader, LOGIN), "OooOO0o", void.class,
                        type(loader, FRAGMENT), int.class), rule, null);
                return;
            default:
                throw new IllegalArgumentException();
        }
    }

    /** Keep the original list if its shape, type or order has changed. */
    public static Object tabs(Object value, Method key) throws ReflectiveOperationException {
        if (!(value instanceof List<?>)) return value;
        List<?> source = (List<?>) value;
        String[] expected = {"calendar", "schedule", "learn", "mine"};
        if (source.size() != expected.length) return value;
        ArrayList<Object> copy = new ArrayList<>(3);
        for (int i = 0; i < expected.length; i++) {
            Object tab = source.get(i);
            if (!key.getDeclaringClass().isInstance(tab) || !expected[i].equals(key.invoke(tab))) {
                return value;
            }
            if (!"learn".equals(expected[i])) copy.add(tab);
        }
        return copy;
    }

    private static View find(View root, int id, String name) {
        View view = root.findViewById(id);
        if (view == null || !name.equals(view.getResources().getResourceEntryName(id))) return null;
        return view;
    }

    private static void hideProfileRow(View root, int id, String name) {
        View row = find(root, id, name);
        if (!(row instanceof LinearLayout)) return;
        row.setVisibility(View.GONE);
        if (!(row.getParent() instanceof LinearLayout)) return;
        LinearLayout list = (LinearLayout) row.getParent();
        int pos = list.indexOfChild(row);
        View divider = pos > 0 ? list.getChildAt(pos - 1) : null;
        // Only the plain, unlabelled separator immediately above this row belongs to it.
        if (divider != null && divider.getClass() == View.class && divider.getId() == View.NO_ID) {
            divider.setVisibility(View.GONE);
        }
    }

    /** Only touch views returned by the profile fragment. Never change identity or VIP state. */
    public static void trimProfile(Object fragment, Object result, Method cardGetter)
            throws ReflectiveOperationException {
        if (!(result instanceof View)) return;
        View root = (View) result;
        View login = find(root, 0x7f0907a2, "mine_user_login_view");
        View card = find(root, 0x7f090720, "ll_mine_vip_card");
        if (login != null) login.setVisibility(View.GONE);
        hideProfileRow(root, 0x7f09071b, "ll_mine_tab_content_view_my_collection");
        hideProfileRow(root, 0x7f09071f, "ll_mine_tab_content_view_vip");
        hideProfileRow(root, 0x7f090717, "ll_mine_tab_content_view_course");
        hideProfileRow(root, 0x7f09071e, "ll_mine_tab_content_view_qr_scan");
        // In 6.9.2 "kf" is 帮助与反馈. The adjacent "new_help_feedback" row is 常见问题.
        hideProfileRow(root, 0x7f090719, "ll_mine_tab_content_view_kf");
        if (card != null) {
            card.setVisibility(View.GONE);
            // The fragment caches this ComposeView in a Kotlin lazy property. Detach only
            // that same instance, before its first window attachment, keeping the cache valid.
            if (card.getWindowToken() == null && card.getParent() instanceof LinearLayout
                    && cardGetter.invoke(fragment) == card) {
                ((LinearLayout) card.getParent()).removeView(card);
            }
        }
    }

    public static void note(int rule) {
        if (NOTED[rule]) return;
        NOTED[rule] = true;
        Log.i(TAG, "已处理 " + LABELS[rule]);
    }

    public static void warn(int rule, Throwable cause) {
        Log.w(TAG, "跳过 " + LABELS[rule] + " (" + cause.getClass().getSimpleName() + ")");
    }
}
