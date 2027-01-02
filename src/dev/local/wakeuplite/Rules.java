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

/** Main process only. All rule groups require the same exact host build. */
public final class Rules {
    public static final String PKG = "com.suda.yzune.wakeupschedule";
    static final String TAG = "WakeUpLite";
    private static final String VERSION_NAME = "7.0.0";
    private static final long VERSION_CODE = 590;
    static final String WARMUP_METHOD = "o0000OoO";
    static final String LOGIN_ROUTER = "o0o0OoO.o000OO";
    private static final String MAIN = PKG + ".tab.pages.main.";
    private static final String PROFILE = PKG + ".profile.pages.main.";
    private static final String FRAGMENT = "androidx.fragment.app.Fragment";
    private static final String CHECK = PKG + ".launch.popup.HomeDialogHelper$initData$2$checkUpdateJob$1";

    public static final int TABS = 0, UPDATE = 1, WARMUP = 2, PROFILE_UI = 3,
            LOGIN_ACTIVITY = 4, LOGIN_FRAGMENT = 5,
            VIP_CHECK = 6, VIP_USER = 7, VIP_LOGIN = 8, VIP_CARD = 9;
    private static final String[] LABELS = {
            "学习页", "首页更新检查", "号码预登录", "我的页面", "登录入口 A", "登录入口 B",
            "会员判定", "会员身份", "登录状态", "会员卡片"
    };
    private static final boolean[] NOTED = new boolean[LABELS.length];

    private Rules() {}

    public interface Installer {
        void register(Executable target, int rule, Method accessor);
    }

    public static boolean matches(String name, long build) {
        return VERSION_NAME.equals(name) && build == VERSION_CODE;
    }

    static boolean supports(Application app) {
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
        if (!supports(app)) return;
        int count = 0;
        for (int rule = 0; rule < LABELS.length; rule++) {
            try {
                resolve(app.getClassLoader(), installer, rule);
                count++;
            } catch (Exception | LinkageError | XposedFrameworkError e) {
                warn(rule, e);
            }
        }
        Log.i(TAG, "已注册 " + count + "/" + LABELS.length + " 项，仅限主进程 "
                + VERSION_NAME + " (" + VERSION_CODE + ")");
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

    private static void resolve(ClassLoader loader, Installer hooks, int rule)
            throws ReflectiveOperationException {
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
                Method warm = method(type(loader, MAIN + "ScheduleActivity"), WARMUP_METHOD, void.class);
                Class<?> job = type(loader, MAIN + "ScheduleActivity$preOptimizeLogin$1");
                if (!warm.equals(job.getEnclosingMethod())) throw new NoSuchMethodException();
                hooks.register(warm, rule, null);
                return;
            case PROFILE_UI:
                Class<?> profile = type(loader, PROFILE + "ProfileMainFragment");
                method(profile, "o00Oo0", type(loader, "androidx.compose.ui.platform.ComposeView"));
                hooks.register(method(profile, "onCreateView", View.class,
                        LayoutInflater.class, ViewGroup.class, Bundle.class), rule, null);
                return;
            case LOGIN_ACTIVITY:
                hooks.register(method(type(loader, LOGIN_ROUTER), "OooOO0O", void.class,
                        Activity.class, int.class), rule, null);
                return;
            case LOGIN_FRAGMENT:
                hooks.register(method(type(loader, LOGIN_ROUTER), "OooOO0o", void.class,
                        type(loader, FRAGMENT), int.class), rule, null);
                return;
            case VIP_CHECK:
                // o0ooO000.OooOo00.OooO00o(): the single local VIP predicate used by all
                // 7.0.0 feature gates (modes, skins, member page and ad-free branches).
                hooks.register(method(type(loader, "o0ooO000.OooOo00"), "OooO00o", boolean.class),
                        rule, null);
                return;
            case VIP_USER:
                // o0o0OOo0.o0000O00.OooO(): returns the cached UserInfo. Supplying an active
                // VIP identity also makes ScheduleSpUtils' own vipStatus checks pass.
                hooks.register(method(type(loader, "o0o0OOo0.o0000O00"), "OooO",
                        type(loader, "com.suda.yzune.wakeupschedule.login.api.UserInfo")), rule, null);
                return;
            case VIP_LOGIN:
                // o0o0OOo0.o0000O00.OooOO0(): local logged-in state. It lets the claim be
                // the VIP account and gives per-user display/mode keys a stable uid.
                hooks.register(method(type(loader, "o0o0OOo0.o0000O00"), "OooOO0", boolean.class),
                        rule, null);
                return;
            case VIP_CARD:
                // ProfileMainFragment.o00oO0o(fragment, state): refresh of the "我的" VIP card.
                // The original runs first; the result is then pinned to the active VIP state.
                Class<?> profileType = type(loader, PROFILE + "ProfileMainFragment");
                hooks.register(method(profileType, "o00oO0o", type(loader, "kotlin.Unit"),
                        profileType, type(loader, PROFILE + "OooO00o")), rule, null);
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

    private static View find(View root, String name) {
        // 7.0.0 renumbered the views but retained the host's resource names.
        int id = root.getResources().getIdentifier(name, "id", PKG);
        return id == 0 ? null : root.findViewById(id);
    }

    private static void hideProfileRow(View root, String name) {
        View row = find(root, name);
        if (!(row instanceof LinearLayout)) return;
        row.setVisibility(View.GONE);
        if (!(row.getParent() instanceof LinearLayout list)) return;
        int pos = list.indexOfChild(row);
        View divider = pos > 0 ? list.getChildAt(pos - 1) : null;
        // Only the plain, unlabelled separator immediately above this row belongs to it.
        if (divider != null && divider.getClass() == View.class && divider.getId() == View.NO_ID) {
            divider.setVisibility(View.GONE);
        }
    }

    /** Only touch views returned by the profile fragment. Keep the VIP card and row in place. */
    public static void trimProfile(Object fragment, Object result) {
        if (!(result instanceof View root)) return;
        View login = find(root, "mine_user_login_view");
        if (login != null) login.setVisibility(View.GONE);
        hideProfileRow(root, "ll_mine_tab_content_view_my_collection");
        hideProfileRow(root, "ll_mine_tab_content_view_course");
        hideProfileRow(root, "ll_mine_tab_content_view_qr_scan");
        // "kf" is 帮助与反馈. The adjacent "new_help_feedback" row is 常见问题.
        hideProfileRow(root, "ll_mine_tab_content_view_kf");
        // Show the active VIP card immediately instead of waiting for the banner network flow.
        if (find(root, "ll_mine_vip_card") != null) {
            VipUnlock.showCard(fragment, fragment.getClass().getClassLoader());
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
