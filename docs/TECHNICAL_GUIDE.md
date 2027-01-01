# HMSPush 技术架构与开发指南

本文面向 HMSPush 维护者与自动化 Agent，简明说明项目的核心原理、Hook 切点、跨进程契约、扩展方式与排障要点。

> 安全提示：项目会修改系统通知权限校验、目标应用设备画像以及可选的签名校验。请仅在自有设备、可信应用和明确授权的场景下启用，并尽量缩小作用域。

## 1. 架构概览

HMSPush **不接管 HMS 的网络收包协议，也不重写 Push 服务端**。它保留 HMS Core 的注册、长连接、消息解析与通知构建逻辑，仅改写两个边界：

1. **目标应用侧**：伪装华为/EMUI 环境，使应用初始化并注册 HMS Push 通道。
2. **HMS Core / 系统侧**：把缺失的华为 HSF 通知中心伪装为可用，并接管 `HwNotificationManager` 的通知发布调用，由模块代为发布系统通知，从而在不拉起目标应用的情况下收到通知。

> 边界说明：“不拉起目标应用”仅针对 notification / self-show 消息；data / passby 透传消息仍通过 `com.huawei.push.msg.PASSBY_MSG` 绑定拉起目标应用。

```mermaid
flowchart LR
    A["目标应用进程"] -->|"设备/渠道伪装"| B["向 HMS Core 注册 Push"]
    C["HMS Core Push Kit"] --> D["解析消息并构建 Notification"]
    B --> C
    D --> E["HookPushNC / HwNotificationManager"]
    E --> F["NotificationManagerEx (Handler 责任链)"]
    F -->|"system_server Hook 就绪"| G["SystemNotificationManager"]
    G --> H["INotificationManager (归属目标包)"]
    F -->|"系统 Hook 不可用"| I["SelfNotificationManager (归属 HMS Core)"]
```

三个运行域的职责：

| 运行域 | 入口 | 核心职责 |
|---|---|---|
| `android` / `system_server` | `HookSystemService` | 放宽 HMS 代发通知与 Shortcut 的身份校验；提供就绪哨兵；绑定 HMS Core 保活 |
| `com.huawei.hwid.core` | `HookHMS` | 监听动态 Push/Runtime Kit；接管 HSF 通知 API；提供 Binder 桥、历史、图标、保活与注销 |
| 作用域内目标应用 | `FakeDevice` | 伪造 EMUI/品牌属性、适配个别厂商通道判断、按配置绕过 HMS 签名检查 |

Legacy 默认作用域定义在 `app/src/main/res/values/arrays.xml`（`com.huawei.hwid`、`android`）；Modern API 102 定义在 `app/src/main/resources/META-INF/xposed/scope.list`（`com.huawei.hwid`、`system`）。需要设备伪装的目标应用须手动加入作用域。

## 2. 模块结构与构建入口

最终构建为单个 APK，包含五个 Gradle 模块：

| 模块 | 职责 |
|---|---|
| `app` | Compose/Mavericks UI、AIDL 客户端、Zygisk allowlist 管理、Legacy/Modern Xposed 入口类 |
| `xposed` | 全部运行时 Hook（`system_server`、HMS Core、动态 Kit、通知后端、设备伪装）与 `XPosedX` DSL |
| `xposed-kit` | 框架无关的 Hook/运行时抽象层，适配 Legacy API 82 与 Modern libxposed API 102 |
| `reflect-kit` | 独立反射查找与调用库（精确/最佳匹配、父类字段查找、成员缓存，抛出标准 Java 反射异常） |
| `common` | App 与 Hook 共享契约（AIDL、Parcelable、`BridgeUri`、`BinderCursor`、`ContentModel`） |

### 双入口与框架兼容边界

- **Legacy 入口**：`app/src/main/assets/xposed_init` → `one.yufz.hmspush.app.xposed.LegacyHmsPushEntry`（API 82，兼容 LSPatch 等）。
- **Modern 入口**：`app/src/main/resources/META-INF/xposed/java_init.list` → `one.yufz.hmspush.app.xposed.ModernHmsPushEntry`，配合 `module.prop`（`minApiVersion=102`、`targetApiVersion=102`）与 `scope.list`（兼容 Vector 2.2+、LSPosed 2.2+）。
- **不兼容 API 100/101 中间版本**（如 LSPosed 1.9.2、Vector 1.10–2.1）：这些框架会优先加载非空的 `java_init.list` 且不回退到 `xposed_init`，同时不兼容 API 102 入口签名。修改入口结构或 `module.prop` 时须评估此边界。

### 构建与 R8 保留契约

- 版本号由构建脚本从 Git tag（`versionName`，缺失回退 `0.0`）与 `refs/remotes/origin/master` commit 数（`versionCode`，缺失回退 `1`）派生；工具链与 SDK 版本以 `gradle/libs.versions.toml` 及各模块 `build.gradle.kts` 为准；Android P+ 通过 HiddenApiBypass 访问隐藏 API。
- Release 开启 R8，关键保留契约位于 `app/proguard-rules.pro`、`xposed/consumer-rules.pro`、`xposed-kit/consumer-rules.pro` 与 `common/consumer-rules.pro`：
  - 精确类名：`LegacyHmsPushEntry`、`ModernHmsPushEntry`、`com.huawei.android.app.NotificationManagerEx`。
  - 反射协议：`ContentModel` 子类的 public 无参构造与静态 `PROPERTIES` 字段；所有 `IFakeDevice` 实现及其无参构造。

## 3. Xposed 分派与动态 Kit 发现

### 3.1 进程路由与防护

两个入口先初始化各自的 `HookApi` 与日志/反优化桥，再由 `HookEntryDispatcher` 按初始 `ClassLoader` 幂等（`doOnce`）路由：

| 条件 | 动作 |
|---|---|
| `processName` 为 `android`/`system` 且 `packageName == "android"`，或 Modern 的 `onSystemServerStarting()` | `HookSystemService().hook(classLoader)` |
| 其他 `processName` 为 `android`/`system` 或 `Process.myUid() == Process.SYSTEM_UID` 的包/进程 | 明确忽略，防止误注入 `FakeDevice` |
| `package == "com.huawei.hwid"` 且 `process == "com.huawei.hwid.core"` | `HookHMS().hook(HookTarget)` |
| HMS Core 其他进程 / `com.android.systemui` | 忽略 |
| 其他作用域进程 | `FakeDevice.fake(HookTarget)` |

Modern 入口在 `onModuleLoaded()` 中记录 `param.isSystemServer`，为 `true` 时直接跳过 `onPackageReady()`，与 `HookEntryDispatcher.route()` 形成双重防护。

### 3.2 `XPosedX` 关键语义

`xposed/src/main/java/one/yufz/xposed/XPosedX.kt` 提供 `hookMethod`、`hookConstructor`、`hookAllMethods`、`doBefore`、`doAfter`、`replace` 与回调内 `unhook()`：

- `replace { value }` 在 before 阶段写入 `result` 并跳过原方法；回调抛异常会直接传播给调用方（`HookDecision.Throw`）。
- `doBefore` 手动设置 `result`（即使为 `null`）也会跳过原方法；`doBefore`/`doAfter` 异常默认按 `CallbackErrorPolicy.PROTECTIVE` 记录日志并恢复现场。
- `hookMethod` / `findMethodExact` 仅查找目标类自身声明的方法（`findDeclaredMethod`），不向上误匹配父类。
- 基于 `reflect-kit` 的查找和调用抛出标准 Java 反射异常（`ClassNotFoundException`、`NoSuchMethodException`、`NoSuchFieldException`），不再抛出旧版 `XposedHelpers` 的 `*Error`。

### 3.3 动态 ClassLoader 发现

HMS Core 的 Push 逻辑位于动态加载的 Kit 模块，而非主 APK。`HookHMS` 监听 `DexClassLoader` 的所有构造并在完成后检查 `dexPath`：

- 包含 `com.huawei.hms.push`：安装 `HookPushNC`（现代 HSF 路径）或进入 legacy `Class.forName` 分支。
- 包含 `com.huawei.hms.runtimekit`：安装 `RuntimeKitHook` 与 `HookLegacyTokenRequest`。

> 注意：`doOnce` 仅保证根 ClassLoader 分派幂等，不覆盖后续动态 Kit ClassLoader；且当前 `if (push) ... else if (runtime)` 分支在组合 `dexPath` 同时包含两者时只会命中 Push 分支。

## 4. 通知接管链路

### 4.1 HMS 通知中心切点

原生非华为设备因缺少华为 HSF 服务，HMS Push Kit 会通过 `NOTIFY_MSG` 绑定拉起目标应用。本项目在稳定的公开 facade 层拦截：

1. **`FakeHsf`**：Hook `HsfAvailability.getInstance()` 与 `HsfApi.newInstance(...)`，拿到实际运行对象后一次性 Hook 其真实类的 `isHuaweiMobileServicesAvailable(Context) -> 0` 和 `isConnected() -> true`（避免硬编码混淆类名）。
2. **`HookPushNC`**：接管 `com.huawei.hsf.notification.HwNotificationManager` 的以下静态方法：
   - `isSupportHmsNc(HsfApi)` → 返回 `true`
   - `areNotificationsEnabled`、`createNotificationChannels`、`getNotificationChannels`（实际返回单个 Channel）、`deleteNotificationChannel`、`notify`、`cancelNotification` → 转发给 `NotificationManagerEx`。
3. **Legacy 兜底**：若 Push ClassLoader 不存在 `HwNotificationManager` 但存在 `PushSelfShowMessage`，则 Hook `Class.forName`，将对 `com.huawei.android.app.NotificationManagerEx` 的反射请求导向模块内同名类。
4. **辅助调整**：Hook `PendingIntent.getActivity`（4 参 / 5 参）与 `PendingIntent.getBroadcast`（4 参），为 `PushEarthquakeActivity` 追加 `FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS`，并在进程内弱引用缓存点击事件（`selfshow_event_id == "1"`）的 `selfshow_info` 供 `DirectActivityIntentHandler` 使用。

### 4.2 两套通知后端

`NotificationManagerEx` 首次初始化时查询 `HookSystemService.isSystemHookReady` 并静态缓存后端选择（若初始化早于 system_server 就绪，会持续使用 Self 后端直至重启 HMS Core）：

| 维度 | `SystemNotificationManager` | `SelfNotificationManager` |
|---|---|---|
| 要求 `android`/`system` scope | 是 | 否 |
| 发布方式 | 隐藏 `INotificationManager` Binder | 普通 `NotificationManager` |
| 归属与 Channel | 归属目标应用，Channel 前缀 `[HMS]` | 归属 HMS Core，Channel 名和 `subText` 显示目标应用名 |
| 开关查询与 ID 空间 | 查询目标包真实状态；各包 ID 独立 | 固定返回 `true`；多包共享 HMS 命名空间 |

- Android Q+ 通过 `INotificationManager` 发布/部分取消调用传入 `opPkg = "android"`，与系统侧 Hook 配合通过校验。
- Android 17 QPR3+ / Android 18 将 `deleteNotificationChannel` 改为三参数 `(String, String, int)`：`SystemNotificationManager` 先试两参数、捕获 `NoSuchMethodException` 后回退三参数；`NmsPermissionHooker.findDeleteNotificationChannelMethod()` 则优先探测三参数再回退两参数。

### 4.3 `system_server` 权限放宽

`HookSystemService` 在 `NotificationManagerService.onStart()` 安装 Binder Stub Hook 并启动保活：

- **`NmsPermissionHooker`**：当 `Binder.getCallingUid() == HMS UID` 且目标包非 HMS 时，调用 `Binder.clearCallingIdentity()`（部分方法同时将 `opPkg` 设为 `"android"`）；另外 Hook `isSystemConditionProviderEnabled`（私有就绪哨兵）、`isPackageSuspendedForUser`、`isCallerAndroid` 及 `PreferencesHelper`/`RankingHelper.deleteNotificationChannel`（修正目标 UID）。
- **`ShortcutPermissionHooker`**：caller 为 HMS 时清除调用身份（未按目标包做额外限制）。

### 4.4 通知 Handler 责任链

进入后端前按固定顺序执行：

| 顺序 | Handler | 作用 |
|---:|---|---|
| 1 | `LocalOnlyFlagHandler` | 清除 `FLAG_LOCAL_ONLY` 与旧版 extras |
| 2 | `LabelHandler` | 仅 Self 后端设置目标应用名 `subText` |
| 3 | `IconHandler` | 按配置替换 small icon 与 tint color |
| 4 | `DirectActivityIntentHandler` | 按配置将 `contentIntent` 从 HMS 中转页改写为可安全直达的目标应用 Activity（解析/权限校验失败时保留原 `contentIntent`） |
| 5 | `GroupNotificationHandler` | 按目标包分组，发完 child 后直接向后端发布克隆的 summary（不经过后续 Handler） |
| 6 | `GroupByIdHandler` | 同 ID 已存在时合并为 `InboxStyle` |
| 7 | `FinalHandler` | 调用通知后端发布，终止责任链 |

## 5. Binder 桥、注册与注销

### 5.1 App ↔ HMS Core Binder 桥

模块不声明自己的 exported 组件，而是 Hook HMS Core 已导出的 `ModuleQueryProvider.query()`，通过 `MatrixCursor.extras["binder"]`（`BinderCursor`）将 `HmsPushService`（`HmsPushInterface` AIDL）返回给 App 侧 `HmsPushClient`：

| URI 路径 | 用途 |
|---|---|
| `hmspush/service` | query 返回 `HmsPushService` Binder |
| `hmspush/disableSignature` | query 返回签名绕过开关（供目标应用读取） |
| `hmspush/sign` | 仅作 `ContentObserver` 变更信号（直接 query 抛异常） |
| `hmspush/history` | 仅作 `ContentObserver` 变更信号（直接 query 抛异常） |

- **AIDL 与存储**：提供版本查询、注册列表/模拟注销、推送历史、`PrefsModel` 读写、图标读写（批量 `getAllIcon()` 通过 `ParcelFileDescriptor` 传递文件，避免大对象塞入 Binder）、杀 HMS 进程、清理 HMS Channel。数据存放在 HMS Core 的 device-protected storage。
- **契约约束**：跨进程兼容性通过 `API_VERSION` 按严格相等校验（升级契约须同步递增）；`ContentModel` 依赖无参构造与静态 `PROPERTIES` 做反射序列化，新增字段须同步更新主构造、默认值与 `PROPERTIES`。
- **偏好生效时机**：`groupMessageById`、`directOpenActivity`、`useCustomIcon`、`tintIconColor` 下一条通知生效；`keepAlive` 控制 HMS 前台服务（不影响 `system_server` 绑定）；`hideAppIcon` 在 App 侧直接启停 launcher alias；`disableSignature` 在 HMS 侧即时生效，在目标应用侧需重启目标进程生效。

### 5.2 注册观察、模拟注销与 Legacy Token

- **`PushSignWatcher`**：监听 HMS device-protected SharedPreferences `PushSign`（key 格式 `package/userId[/subject]`），通过 `hmspush/sign` 通知 UI。
- **模拟注销（`RuntimeKitHook`）**：捕获 `KitContext.registerReceiver()` 中同时监听 `PACKAGE_REMOVED`、`PACKAGE_DATA_CLEARED` 和 `package` scheme 的 receiver；注销时直接构造 `PACKAGE_REMOVED` Intent 调用其 `onReceive()`。
- **`HookLegacyTokenRequest`**：监听 `KmsMessageCenter.register("push.gettoken", ...)`，拦截 `TokenResp` 响应并补发 `com.huawei.android.push.intent.REGISTRATION` 广播。

## 6. 设备伪装、签名绕过与保活

### 6.1 设备伪装与 OAID

- **通用属性（`Common` / `FakeProperty`）**：改写 `Build.BRAND`/`MANUFACTURER`、Hook `SystemProperties.get` 与简单 `Runtime.exec("getprop ...")`，伪造 `Huawei`/`HUAWEI`、`EmotionUI_8.0.0`、`ro.build.hw_emui_api_level=21`，并清空 `ro.miui.ui.version.name`。不覆盖 native property 读取或 `exec(String[])`。
- **包级策略**：QQ/TIM（仅主进程与 `:MSF`）、美团系（仅 EMUI 版本）、支付宝（`HuaWeiPushWorker` boolean 方法返 `true`）、拼多多（启用 `HwPushReceiver`）、抖音（改写 `rom=EMUI-*`）、王者/TPNS（`ChannelUtils`）、酷安（延迟 TPNS + 启用组件）。
- **OAID 隐私**：所有普通目标应用在 Application attach 后将 `Settings.Global` 的 `pps_oaid` 改为全零 UUID、`pps_track_limit` 改为 `true`。
- **注意区分两套配置**：`xposed/.../fakedevice/FakeDevice.kt` 是 Xposed 运行时包策略映射；`app/.../fake/FakeDeviceConfig.kt` 仅管理外部 Zygisk 模块的 allowlist，Xposed 侧不会读取它。

### 6.2 可选签名绕过（`disableSignature`）

- **目标应用侧（`FakeHmsSignature`）**：改写查询 HMS `PackageInfo` 时的 legacy `signatures[0]`，并让 `ReadApkFileUtil.verifyApkHash` 返回 `true`（必要时监听 `DexClassLoader`）。仅在 attach 时决定是否安装，关闭需重启目标应用。
- **HMS Core 侧**：拦截包含 `auth.checkFingerprint` 的 `CheckFingerprintRequest.parseEntity()` 直接返回成功 JSON，按请求读取开关。

### 6.3 保活与空白任务页

- **`KeepHmsAlive`（`system_server`）**：在 `NotificationManagerService.onStart()` 后常驻以 `BIND_AUTO_CREATE | BIND_IMPORTANT` 绑定 `HMSCoreService`，断连后按 ~1.5x 退避重连（上限 30s），**不受 UI `keepAlive` 开关控制**。
- **`HookForegroundService`（HMS Core）**：受 UI `keepAlive` 控制，通过低重要度通知（固定 ID `11111`）将 `HMSCoreService` 前台化，并在 `onCreate` 通知 App 桥已就绪。
- **空白任务页**：复用 `JumpActivity`（携带私有 extra 时忽略首次 `finish()` 并插入 `DummyFragment`）供用户在最近任务中锁定 HMS Core。

## 7. 扩展指南与已知边界

### 扩展要点

- **新增通知 Handler**：实现 `NotificationHandler`，在 `careAbout()` 做无副作用过滤，修改时克隆通知并只调用一次 `chain.proceed()`；需要影响 group summary 的逻辑须放在 `GroupNotificationHandler` 之前；保持 `FinalHandler` 在末尾。
- **新增设备伪装策略**：实现带无参构造的 `IFakeDevice`（可继承 `Common`），限制目标进程并捕获反射异常，注册到 `xposed/.../fakedevice/FakeDevice.kt` 的策略映射表（勿改 App 侧 Zygisk 配置）。
- **新增偏好 / AIDL 方法**：偏好须同步更新 `PrefsModel` 主构造、默认值与 `PROPERTIES`；AIDL 仅追加在接口尾部以避免破坏 transaction code，跨进程契约变更须提升 `API_VERSION`。
- **适配新 HMS / Android 版本**：优先选择未混淆的稳定 facade，先反射探测签名再安装 Hook，失败时单点降级，避免阻断 HMS Core 或 `system_server` 启动。

### 已知安全与兼容边界

- **桥接鉴权缺口**：`HookContentProvider.fromHmsPush()` 尚未接入调用点，`HmsPushService` 写方法与图标文件路径缺少 caller UID 及路径穿越校验；`ModuleQueryProvider.query()` 当前对所有请求都设置了 `result`。
- **系统身份恢复**：`NmsPermissionHooker`/`ShortcutPermissionHooker` 调用 `clearCallingIdentity()` 后未保存并恢复 token；`isPackageSuspendedForUser` 仅校验 system UID。
- **多用户限制**：`HookPushNC` 未透传 HSF `userId`，`system_server` 的 `fromHms()` 基于 user 0 获取 HMS UID，工作资料/多用户场景支持不完整。
- **其他已知注意点**：HMS 初始 Hook 顺序安装且缺少单功能异常隔离；`HMSCoreService.onStartCommand` 将可空 Intent 强转非空；`KeepHmsAlive` 未处理 `onNullBinding`；新建 Channel 强制提升为 `IMPORTANCE_HIGH`；Self 后端跨应用共享通知/Channel ID 空间。

## 8. 构建、测试与排查

### 常用命令

```bash
./gradlew :reflect-kit:test :xposed-kit:testDebugUnitTest :xposed:testDebugUnitTest :app:testDebugUnitTest
./gradlew :app:lintDebug
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

- 各模块 JVM 单元测试已接入 `.github/workflows/android.yml`；动态 Kit 与 `system_server` 主链路仍需真机验证。
- `lintDebug` 目前会因 `SelfNotificationManager` 报缺少 `POST_NOTIFICATIONS`（实际运行在 HMS Core 进程）；`assembleRelease` 仅在 `local.properties` 配置签名信息时才会签名。

### 日志排查顺序

所有日志统一带 `[HMSPush]` 前缀，按以下顺序定位问题：

1. 对应入口（Legacy/Modern）是否在目标 package/process 触发。
2. `HookHMS` 是否捕获到 Push `dexPath` 与版本。
3. `HookPushNC.canHook` 是否命中（或回退到 legacy）。
4. `FakeHsf` 是否捕获到 `HsfAvailability`/`HsfApi` 实际实现类。
5. `NotificationManagerEx` 选择了 System 还是 Self 后端。
6. `system_server` 是否安装 NMS/Shortcut Hook、就绪哨兵是否返回 `true`。
7. 通知责任链是否执行到 `FinalHandler`，失败发生在构建、Handler、Binder 还是系统校验阶段。
