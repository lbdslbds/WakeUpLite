package dev.local.wakeuplite;

import android.app.Application;
import android.util.Log;
import android.widget.Toast;

import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class Entry implements IXposedHookLoadPackage {
    private static final AtomicBoolean ready = new AtomicBoolean();

    @Override public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!Rules.PKG.equals(lp.packageName) || !Rules.PKG.equals(lp.processName)) return;
        try {
            Class<?> base = Class.forName(Rules.PKG + ".launch.BaseApplication", false, lp.classLoader);
            XposedBridge.hookMethod(base.getDeclaredMethod("onCreate"), new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (p.hasThrowable() || !(p.thisObject instanceof Application)) return;
                    if (!ready.compareAndSet(false, true)) return;
                    final Application app = (Application) p.thisObject;
                    Rules.install(app, new Rules.Installer() {
                        @Override public void register(Member target, int rule, Method accessor) {
                            XposedBridge.hookMethod(target, new Callback(app, rule, accessor));
                        }
                    });
                }
            });
        } catch (Exception | LinkageError e) {
            Log.w(Rules.TAG, "入口不匹配，保留原行为");
        }
    }

    private static final class Callback extends XC_MethodHook {
        private final Application app;
        private final int rule;
        private final Method accessor;
        private boolean noted;

        Callback(Application app, int rule, Method accessor) {
            this.app = app;
            this.rule = rule;
            this.accessor = accessor;
        }

        private void noteOnce() {
            if (!noted) {
                noted = true;
                Rules.note(rule);
            }
        }

        @Override protected void beforeHookedMethod(MethodHookParam p) {
            try {
                switch (rule) {
                    case Rules.TABS:
                        Object tabs = Rules.tabs(p.args[1], accessor);
                        if (tabs == p.args[1]) return;
                        p.args[1] = tabs;
                        break;
                    case Rules.UPDATE:
                    case Rules.WARMUP:
                        p.setResult(null);
                        break;
                    case Rules.LOGIN_ACTIVITY:
                    case Rules.LOGIN_FRAGMENT:
                        p.setResult(null);
                        Toast.makeText(app, "精简模块已关闭 WakeUp 账号登录", Toast.LENGTH_SHORT).show();
                        break;
                    default:
                        return;
                }
                noteOnce();
            } catch (Exception | LinkageError e) {
                Rules.warn(rule, e);
            }
        }

        @Override protected void afterHookedMethod(MethodHookParam p) {
            if (rule != Rules.PROFILE_UI || p.hasThrowable()) return;
            try {
                Rules.trimProfile(p.thisObject, p.getResult(), accessor);
                noteOnce();
            } catch (Exception | LinkageError e) {
                Rules.warn(rule, e);
            }
        }
    }
}
