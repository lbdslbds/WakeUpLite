package dev.local.wakeuplite

import android.widget.Toast
import com.highcapable.yukihookapi.annotation.xposed.YukiHookXposed82Entry
import com.highcapable.yukihookapi.hook.factory.encase
import com.highcapable.yukihookapi.hook.xposed.YukiHookXposedModule

/** YukiHook 1.5.2 adapter. It shares all lookups and filters with the small API 82 build. */
@YukiHookXposed82Entry(modulePackageName = "dev.local.wakeuplite", generateModuleStatus = false)
object YukiEntry : YukiHookXposedModule {
    override fun onHook() = encase {
        loadApp(Rules.PKG) {
            withProcess(Rules.PKG) {
                withApplicationReady { app ->
                    Rules.install(app) { target, rule, accessor ->
                        var noted = false
                        fun noteOnce() {
                            if (!noted) {
                                noted = true
                                Rules.note(rule)
                            }
                        }
                        target.hook {
                            when (rule) {
                                Rules.TABS -> before {
                                    val previous = args[1]
                                    val tabs = Rules.tabs(previous, accessor)
                                    if (tabs !== previous) {
                                        arg(1).set(tabs)
                                        noteOnce()
                                    }
                                }
                                Rules.PROFILE_UI -> after {
                                    Rules.trimProfile(instance, result, accessor)
                                    noteOnce()
                                }
                                Rules.UPDATE, Rules.WARMUP -> before {
                                    result = null
                                    noteOnce()
                                }
                                Rules.LOGIN_ACTIVITY, Rules.LOGIN_FRAGMENT -> before {
                                    result = null
                                    Toast.makeText(app, "精简模块已关闭 WakeUp 账号登录", Toast.LENGTH_SHORT).show()
                                    noteOnce()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
