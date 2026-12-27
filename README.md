# WakeUp 精简

[![Android](https://github.com/lbdslbds/WakeUpLite/actions/workflows/android.yml/badge.svg)](https://github.com/lbdslbds/WakeUpLite/actions/workflows/android.yml)

这是为不使用 WakeUp 账号的用户编写的非官方 LSPosed 模块，适配 Android 版 WakeUp 课程表 6.9.2（版本码 582）。两个版本都使用 [libxposed API 102](https://libxposed.github.io/api/io/github/libxposed/api/XposedInterface.html#API_102)，仅在 `com.suda.yzune.wakeupschedule` 主进程运行。模块不修改原安装包，不清除应用数据。

## 功能范围

- 在主页适配器接收页面列表时移除“学习”，保留“日程、课表、我的”及其顺序。列表不符合预期时保留原样。
- 跳过首页自动更新检查任务。保留“关于”页面的手动检查和其他首页任务。请定期到应用商店确认安全更新。
- 跳过首页启动的一键登录预热，关闭已定位的两个 WakeUp 账号登录入口。需要登录、同步或查看会员信息时先禁用模块并重启 WakeUp。
- 在“我的”中隐藏账号入口、会员卡片、“会员专属”和“我购买的课程”及对应分隔线。保留“我的收藏”、扫码和设置等入口。隐藏菜单不会删除课程或订单记录。
- 保留教务系统登录和课表导入逻辑。模块不读取验证码，不更改账号状态、订阅状态或付费权限。

本模块只拦截上述调用。其他路径仍可能加载 SDK。学习页的 WebView 使用延迟初始化，从不打开该页时，启动内存的变化可能很小。不同渠道、热更新及设备环境都可能影响结果。

## 安装和恢复

1. 使用 Android 8 或更高版本，确认 LSPosed 支持 libxposed API 102，并核对 WakeUp 的版本。
2. 安装一种已签名的模块 APK。在 LSPosed 中启用「WakeUp 精简」，确认作用域只有「WakeUp 课程表」。从旧入口版本升级后请重新检查启用状态。模块没有单独的桌面图标。
3. 强制停止 WakeUp 后重新打开。核对底部导航、周次切换、我的页面、手动检查更新以及课表导入。
4. 要恢复原行为，在 LSPosed 中关闭模块，再强制停止并重新打开 WakeUp。无需清除数据。

## 云端构建

推送到 `main`、提交拉取请求或在 [Actions](https://github.com/lbdslbds/WakeUpLite/actions/workflows/android.yml) 中选择 **Run workflow** 都会触发编译和测试。每次构建提供两个版本，包名相同，任选其一。

| 版本 | 入口 | 适用场景 |
| --- | --- | --- |
| lite | 原生 libxposed API 102 | 日常使用，尽量减少模块依赖 |
| yuki | [YukiHook 1.5.2](https://github.com/HighCapable/YukiHook/releases/tag/1.5.2) 的 libxposed 运行库 | 使用 Kotlin 扩展规则 |

两版都在 `META-INF/xposed` 声明入口，最低和目标 API 均为 102，作用域固定为 WakeUp。Lite 使用 `onPackageReady` 和 `hook(...).intercept(...)`。Yuki 通过 `@YukiHookLibXposedEntry` 生成入口，使用 `intercept` 和 `proceed`。更新后请重启 WakeUp，模块未启用热重载。

从工作流的 Artifacts 下载压缩包。带 `-test.apk` 的文件由本次任务的临时密钥签名，可直接测试。不同任务的测试签名不同，换版时需要卸载旧的**精简模块**。请保留 WakeUp 课程表本体。带 `-unsigned.apk` 的文件供维护者用固定私钥签名后分发。构建任务不持有长期签名密钥。

## 验证

运行 `adb logcat -s WakeUpLite:I` 可查看规则注册和首次执行情况。注册成功只表示找到了方法。使用 `adb shell dumpsys meminfo com.suda.yzune.wakeupschedule` 可以比较启用前后同一场景的 TOTAL PSS，建议多次冷启动并比较中位数。

云端测试检查版本门槛、页面顺序、对象复用和异常输入，并校验签名前后的 API 102 入口、DEX 继承关系、唯一作用域和课程菜单规则。需要检查具体 APK 的方法签名时，可以在本地执行 `python tests/verify_apk.py WakeUp-6.9.2.apk`。测试不上传原包，也不能代替真机验证。
