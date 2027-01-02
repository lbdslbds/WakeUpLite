package dev.local.wakeuplite;

import android.app.Application;
import android.content.Context;
import android.util.Log;
import android.widget.Toast;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.error.XposedFrameworkError;

/** libxposed API 102 entry. The framework supplies all API classes at runtime. */
public final class Entry extends XposedModule {
    private final AtomicBoolean installed = new AtomicBoolean();
    private boolean mainProcess;

    @Override public void onModuleLoaded(ModuleLoadedParam param) {
        mainProcess = getApiVersion() >= API_102 && Rules.PKG.equals(param.getProcessName());
    }

    @Override public void onPackageReady(PackageReadyParam param) {
        if (!mainProcess || !param.isFirstPackage() || !Rules.PKG.equals(param.getPackageName())) return;
        try {
            Class<?> base = Class.forName(Rules.PKG + ".launch.BaseApplication", false, param.getClassLoader());
            hook(base.getDeclaredMethod("onCreate"))
                    .setId("wakeuplite.application")
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        if (chain.getThisObject() instanceof Application app && installed.compareAndSet(false, true)) {
                            installEarly(app); // fallback if attachBaseContext was unavailable
                            Rules.install(app, (target, rule, accessor) ->
                                    hook(target).setId("wakeuplite.rule." + rule)
                                            .setExceptionMode(ExceptionMode.PROTECTIVE)
                                            .intercept(call -> handle(call, app, rule, accessor)));
                        }
                        return result;
                    });
            hook(base.getDeclaredMethod("attachBaseContext", Context.class))
                    .setId("wakeuplite.attach")
                    .setExceptionMode(ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        if (chain.getThisObject() instanceof Application app) installEarly(app);
                        return result;
                    });
        } catch (Exception | LinkageError | XposedFrameworkError e) {
            Log.w(Rules.TAG, "部分入口不可用 (" + e.getClass().getSimpleName() + ")");
        }
    }

    private void installEarly(Application app) {
        Telemetry.install(app, (target, block) -> hook(target)
                .setId("wakeuplite.telemetry")
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept(chain -> block.handle()));
        SplashAds.install(app, (target, block) -> hook(target)
                .setId("wakeuplite.ads")
                .setExceptionMode(ExceptionMode.PROTECTIVE)
                .intercept(chain -> block.handle(block.argument < 0
                        ? chain.getThisObject() : chain.getArg(block.argument))));
    }

    private static Object handle(Chain chain, Application app, int rule, Method accessor) throws Throwable {
        switch (rule) {
            case Rules.TABS:
                Object previous = chain.getArg(1);
                Object tabs = Rules.tabs(previous, accessor);
                if (tabs == previous) return chain.proceed();
                Object result = chain.proceed(new Object[]{chain.getArg(0), tabs});
                Rules.note(rule);
                return result;
            case Rules.PROFILE_UI:
                Object view = chain.proceed();
                Rules.trimProfile(chain.getThisObject(), view, accessor,
                        Rules.version(app) == Rules.Version.V700);
                Rules.note(rule);
                return view;
            case Rules.UPDATE:
            case Rules.WARMUP:
                Rules.note(rule);
                return null;
            case Rules.LOGIN_ACTIVITY:
            case Rules.LOGIN_FRAGMENT:
                Rules.note(rule);
                Toast.makeText(app, "精简模块已关闭 WakeUp 账号登录", Toast.LENGTH_SHORT).show();
                return null;
            case Rules.VIP_CHECK:
            case Rules.VIP_LOGIN:
                Rules.note(rule);
                return Boolean.TRUE;
            case Rules.VIP_USER:
                Object original = chain.proceed();
                Rules.note(rule);
                return VipUnlock.upgrade(app.getClassLoader(), original);
            case Rules.VIP_CARD:
                Object cardResult = chain.proceed();
                VipUnlock.showCard(chain.getArg(0), app.getClassLoader());
                Rules.note(rule);
                return cardResult;
            default:
                return chain.proceed();
        }
    }
}
