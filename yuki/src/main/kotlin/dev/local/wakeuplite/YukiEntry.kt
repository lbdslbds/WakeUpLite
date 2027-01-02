package dev.local.wakeuplite

import android.app.Application
import android.content.Context
import android.widget.Toast
import com.highcapable.yukihookapi.annotation.xposed.YukiHookLibXposedEntry
import com.highcapable.yukihookapi.hook.factory.encase
import com.highcapable.yukihookapi.hook.xposed.YukiHookXposedModule

/** YukiHook generates the libxposed entry and META-INF/xposed files at build time. */
@YukiHookLibXposedEntry(
    minApiVersion = 102,
    targetApiVersion = 102,
    scope = [Rules.PKG],
    staticScope = true
)
object YukiEntry : YukiHookXposedModule {
    override fun onHook() = encase {
        loadApp(Rules.PKG) {
            withProcess(Rules.PKG) {
                val ads = SplashAds.Installer { target, block ->
                    target.intercept {
                        block.handle(if (block.argument < 0) instanceOrNull else arg(block.argument))
                    }
                }
                val telemetry = Telemetry.Installer { target, block ->
                    target.intercept { block.handle() }
                }
                fun installEarly(app: Application) {
                    Telemetry.install(app, telemetry)
                    SplashAds.install(app, ads)
                }
                withApplicationReady { app ->
                    installEarly(app)
                    Rules.install(app) { target, rule, accessor ->
                        target.intercept {
                            when (rule) {
                                Rules.TABS -> {
                                    val previous = arg(1)
                                    val tabs = Rules.tabs(previous, accessor)
                                    if (tabs === previous) proceed()
                                    else proceed(arrayOf(arg(0), tabs)).also { Rules.note(rule) }
                                }
                                Rules.PROFILE_UI -> proceed().also { view ->
                                    Rules.trimProfile(instance, view, accessor,
                                        Rules.version(app) == Rules.Version.V700)
                                    Rules.note(rule)
                                }
                                Rules.UPDATE, Rules.WARMUP -> {
                                    Rules.note(rule)
                                    null
                                }
                                Rules.LOGIN_ACTIVITY, Rules.LOGIN_FRAGMENT -> {
                                    Rules.note(rule)
                                    Toast.makeText(app, "精简模块已关闭 WakeUp 账号登录", Toast.LENGTH_SHORT).show()
                                    null
                                }
                                Rules.VIP_CHECK, Rules.VIP_LOGIN -> {
                                    Rules.note(rule)
                                    true
                                }
                                Rules.VIP_USER -> {
                                    val upgraded = VipUnlock.upgrade(app.classLoader, proceed())
                                    Rules.note(rule)
                                    upgraded
                                }
                                Rules.VIP_CARD -> proceed().also {
                                    VipUnlock.showCard(arg(0), app.classLoader)
                                    Rules.note(rule)
                                }
                                else -> proceed()
                            }
                        }
                    }
                }
                // Android creates startup providers before Application.onCreate.
                val base = Class.forName(Rules.PKG + ".launch.BaseApplication", false, hostClassLoader)
                base.getDeclaredMethod("attachBaseContext", Context::class.java).intercept {
                    proceed().also { installEarly(instance<Application>()) }
                }
            }
        }
    }
}
