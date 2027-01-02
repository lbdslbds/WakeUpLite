# WakeUp 精简

[![Android](https://github.com/lbdslbds/WakeUpLite/actions/workflows/android.yml/badge.svg)](https://github.com/lbdslbds/WakeUpLite/actions/workflows/android.yml)

这是为不使用 WakeUp 账号的用户编写的非官方 LSPosed 模块，**仅支持 Android 版 WakeUp 课程表 7.0.0（版本码 590）**。Lite 和 YukiHook 都使用 [libxposed API 102](https://libxposed.github.io/api/io/github/libxposed/api/XposedInterface.html#API_102)，仅在 `com.suda.yzune.wakeupschedule` 主进程运行。模块不修改原安装包，不清除应用数据。

适配以[应用宝](https://sj.qq.com/appdetail/com.suda.yzune.wakeupschedule)原包为准。模块同时核对版本名和完整版本码，任一不匹配时均保留原行为。

**从旧版升级后**，请强制停止并重新打开 WakeUp。模块已移除“我的”页面中额外添加的两个显示开关，旧设置不再生效，无需清除数据。需要调整显示时，请使用 WakeUp 自带的“深色模式”和“简洁模式”。

## 功能范围

- 让冷启动和后台回前台走应用自带的无开屏广告分支。阻止已确认的 FastAd 初始化、广告策略预取、图片预加载和延迟补缓存。
- 跳过已定位的埋点、使用统计、启动性能监控和崩溃上报初始化，拦截对应的事件提交和延迟启动入口。
- 在主页适配器接收页面列表时移除“学习”，保留“日程、课表、我的”及其顺序。列表不符合预期时保留原样。
- 跳过首页自动更新检查任务。保留“关于”页面的手动检查和其他首页任务。请定期到应用商店确认安全更新。
- 跳过首页启动的一键登录预热，关闭已定位的两个 WakeUp 账号登录入口。会员解锁不经过这两个登录入口。
- 在“我的”中显示会员卡片和“会员专属”入口。隐藏账号入口、“我的收藏”、“我购买的课程”、“电脑端扫码”、“帮助与反馈”及对应分隔线，保留“课表设置”、“全局设置”、“常见问题”和“更多”。隐藏菜单不会删除收藏、课程或记录。
- 保留教务系统登录和课表导入逻辑。模块不读取验证码，不上传数据。会员状态只在主进程内本地生效，不改变服务端的账号状态、订阅状态或付费权限。

学习页的 WebView 使用延迟初始化，从不打开该页时，启动内存的变化可能很小。不同渠道、热更新及设备环境都可能影响结果。

## 会员解锁（仅 WakeUp 7.0.0 / 590）

模块只修改 WakeUp 主进程里的四处本地判断，不伪造订单、支付回调或服务器回执。目标类名和方法名按 7.0.0（590）原包核对：

| 目标（7.0.0 混淆名） | 应用内用途 | 拦截结果 |
| --- | --- | --- |
| `o0ooO000.OooOo00.OooO00o()` | 本地 VIP 判定；简洁模式、深色模式、VIP 皮肤、会员专属页和无广告分支共用 | 恒为 `true` |
| `o0o0OOo0.o0000O00.OooO()` | 读取当前 `UserInfo` | 没有资料时返回本地合成的 VIP 资料；已有资料时补全 VIP 字段 |
| `o0o0OOo0.o0000O00.OooOO0()` | 本地登录状态 | 恒为 `true`，使 VIP 资料可作为当前账号，并让显示/模式偏好按固定 uid 保存 |
| `ProfileMainFragment.o00oO0o(fragment, state)` | “我的”页面刷新 VIP 卡片状态 | 先执行原逻辑，再把卡片设为可见并写入“VIP会员 / 尊享权益”状态 |

合成资料：`uid=10001`、`phone/uname/nickName=VIP会员`、`vipStatus=1`、`vipEndTime=4102444800`（2100-01-01 00:00:00 UTC）、`isPermanentVip=1`、`vipType=1`。这些值只在内存里使用，不写入账号数据库，也不发送到网络。

解锁后的 7.0.0 行为：

- “我的”页面显示 VIP 卡片（“VIP会员 / 尊享权益”）和“会员专属”入口，可进入会员专属页。
- 简洁模式、深色模式开关可直接切换，并按 `simple_model_10001`、`dark_model_10001` 保存。
- 课表设置中的 VIP 皮肤不再检查购买回执，可直接应用（皮肤素材仍由应用从正常接口获取）。
- 开屏、插入、信息流广告分支进入 VIP 用户的无广告逻辑；原有的开屏广告拦截规则继续保留。
- 会员专属页里的会员皮肤列表来自应用网络接口，本模块不伪造服务端数据；离线或接口失败时列表可能为空。

## 开屏广告

[SplashAds.java](src/dev/local/wakeuplite/SplashAds.java) 在 WakeUp 主进程的 `BaseApplication.attachBaseContext` 返回后核对版本，提前拦截 FastAd 配置预读及穿山甲的启动监听注册。若早期入口不可用，应用创建后会再尝试注册，已经执行过的初始化无法撤销。

规则覆盖百度、穿山甲、汇川、优量汇、优酷的 5 个初始化入口和 9 个开屏请求入口，包含 FastAd 自有 API 和半屏适配器。若调用仍到达开屏请求入口，模块会通知应用结束等待。不会模拟广告观看成功或发放奖励。

**注意**　这些 SDK 和 FastAd 初始化入口也被其他广告位共用，信息流、插屏和激励广告可能无法使用。需要这些功能时请禁用模块并重启应用。规则不拦截全局网络、图片加载器或系统组件。方法拦截不能保证所有广告类都不被加载，也不能覆盖其他进程或热更新新增的调用。

## 埋点和统计

[Telemetry.java](src/dev/local/wakeuplite/Telemetry.java) 与开屏规则在同一阶段注册，仅针对原包中核对过的具体方法。

| 组件 | 拦截范围 |
| --- | --- |
| NLog、ZybTracker | 应用启动、页面观察器、切换页面时的延迟初始化、事件分发与入队 |
| A/B 测试和内嵌网页 | 实验曝光上报和网页操作统计的观察器注册。保留实验配置、网页加载和教务导入 |
| RLog | 上报组件初始化、首次事件分发和触发后台工作的刷新入口。保留本地日志 |
| 腾讯 RMonitor、Bugly | 启动监控 Provider、应用侧初始化和启动指标。开发者可能收不到远程崩溃报告 |
| 华为 HMS | BI 分析初始化和事件上报。保留推送注册与消息处理 |
| 百度统计 | 预防性拦截 `start` 与 `autoTrace`。原包包含该组件，尚未确认 WakeUp 会主动启动它 |

NLog 和 HMS 可能缓存尚未处理的事件。模块先尝试拦截入队，若关键入口无法注册，则保留该组的初始化。RLog 也会先检查分发和刷新入口。模块保留桌面小组件需要的上下文读取，不更改系统日志、隐私设置、全局网络、提醒调度或课表存储。规则只覆盖指定版本主进程中已定位的路径，无法保证所有 SDK 类都不加载或完全没有数据上报。

## 安装、升级和恢复

从 [GitHub Releases](https://github.com/lbdslbds/WakeUpLite/releases/latest) 下载正式版。日常使用推荐 Lite。Lite 和 YukiHook 使用同一包名和发布证书，任选其一即可。**旧版正式包可直接覆盖升级**，无需卸载模块或清除 WakeUp 数据。临时签名的测试包与正式版签名不同，如提示签名冲突，请只卸载旧的精简模块，保留 WakeUp 课程表本体。

正式版签名证书的 SHA-256 指纹为 `8a5dd8fc6ab986b76ed11f175d5d8cfdf8f8123ef312b311c564d3964fc4ef72`。每个版本的 APK 文件校验值见对应 Release 的 `SHA256SUMS`。

1. 使用 Android 16（API 36）或更高版本，确认 LSPosed 支持 libxposed API 102，并核对 WakeUp 的版本。
2. 安装一种已签名的模块 APK。在 LSPosed 中启用「WakeUp 精简」，确认作用域只有「WakeUp 课程表」。从旧入口版本升级后请重新检查启用状态。模块没有单独的桌面图标。
3. 强制停止 WakeUp 后从桌面打开，再测试从后台返回、小组件刷新、课程提醒和教务导入。确认可以正常切换周次，在“我的”中打开“课表设置”、“全局设置”、“常见问题”和“更多”。
4. 要恢复原行为，在 LSPosed 中关闭模块，再强制停止并重新打开 WakeUp。无需清除数据。

## 云端构建

推送到 `main`、提交拉取请求或在 [Actions](https://github.com/lbdslbds/WakeUpLite/actions/workflows/android.yml) 中选择 **Run workflow** 都会触发编译和测试。每次构建提供两个版本，包名相同，任选其一。

两版在 Ubuntu 26.04 上使用 **Temurin JDK 27** 的最新稳定补丁编译和运行规则测试。Java 和 Kotlin 的 JVM 目标均为 27。云端检查入口和共享规则的类文件版本（71，不启用预览特性），并核对 APK 的最低和目标 API。两版仅支持 **Android 16 及以上**，最低 API 为 36，目标 API 为 37。手机无需安装 JDK。

| 构建工具 | 版本 |
| --- | --- |
| Android 编译 SDK、Build Tools、Command-line Tools | 37.2、37.0.0、24.0 |
| AAPT2、D8/R8 | 9.5.3-16666295、9.6.3 |
| Yuki 的 Gradle、Android Gradle 插件 | 9.9.4、9.5.3 |
| Yuki 的 Kotlin、KSP | 2.5.0、2.3.16 |

| 版本 | 入口 | 适用场景 |
| --- | --- | --- |
| lite | 原生 libxposed API 102 | 日常使用，尽量减少模块依赖 |
| yuki | [YukiHook 1.5.2](https://github.com/HighCapable/YukiHook/releases/tag/1.5.2) 的 libxposed 运行库 | 使用 Kotlin 扩展规则 |

两版都在 `META-INF/xposed` 声明入口，最低和目标 API 均为 102，作用域固定为 WakeUp。Lite 使用 `onPackageReady` 和 `hook(...).intercept(...)`。Yuki 通过 `@YukiHookLibXposedEntry` 生成入口，使用 `intercept` 和 `proceed`。更新后请重启 WakeUp，模块未启用热重载。

从工作流的 Artifacts 下载压缩包。带 `-test.apk` 的文件由本次任务的临时密钥签名，可直接测试。不同任务的测试签名不同，换版时需要卸载旧的**精简模块**。请保留 WakeUp 课程表本体。带 `-unsigned.apk` 的文件供维护者用固定私钥签名后分发。构建任务不持有长期签名密钥。

## 验证

运行 `adb logcat -s WakeUpLite:I` 可查看规则注册和首次执行情况。正常注册时应看到下列数量。

| WakeUp 版本 | 主界面、登录和会员 | 开屏规则 | 统计规则 |
| --- | --- | --- | --- |
| 7.0.0（590） | 10/10（含会员解锁 4 项） | 26/26 | 33/33 |

“已拦截”表示对应调用实际发生。上游拦截生效时，下游 SDK 可能根本不会被调用。使用 `adb shell dumpsys meminfo com.suda.yzune.wakeupschedule` 可以比较启用前后同一场景的 TOTAL PSS，建议多次冷启动并比较中位数。

云端测试检查版本门槛、页面顺序、对象复用、异常输入、开屏返回值和回调，对比[开屏方法签名](tests/splash.txt)和[统计方法签名](tests/telemetry.txt)，并模拟事件入口缺失。云端还校验签名前后的 API 102 入口、DEX 继承关系、唯一作用域、课程菜单、广告和统计规则，检查 APK 中是否残留旧版适配或额外的显示开关。

在项目根目录执行 `python tests/verify_apk.py WakeUp-7.0.0.apk`。脚本从 APK 清单识别包名、版本名与版本码，核对方法签名、开屏适配器继承关系及“我的”页面资源名。测试不上传原包，也不能代替真机验证。
