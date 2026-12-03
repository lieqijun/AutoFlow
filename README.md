# AutoFlow · 自动化引擎

一个轻量的 Android 网络自动化工具：**当触发事件发生 → 如果条件成立 → 就执行动作**。
典型的用法是「离开公司 Wi-Fi 后自动打开移动数据」「到家连上家里的 SSID 就关掉移动数据」。

<p align="left">
  <img alt="minSdk" src="https://img.shields.io/badge/minSdk-24-4a86e8" />
  <img alt="targetSdk" src="https://img.shields.io/badge/targetSdk-35-4a86e8" />
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.0.21-7f52ff" />
</p>

## 功能

- **触发器（当）**：Wi-Fi 连接 / 断开、移动数据连接 / 断开、连接到指定 SSID、定时（时:分:秒）
- **条件（如果）**：Wi-Fi 状态、SSID（是 / 不是）、移动数据开关、时间段（支持跨零点，精确到秒）
- **动作（就）**：Wi-Fi 开关、移动数据开关、应用开关（打开 / 强制关闭）、延时（分 + 秒）、Shell 命令（可选 Root），严格按列表顺序执行
- **重复**：挂在规则上，默认每天，可选生效星期或单次（单次不绑定时间，执行一次后自动关闭规则）
- **常驻监听**：系统广播触发 + 定时规则用系统闹钟精确触发 + 开机自启 + 电池优化白名单引导
- **规则管理**：启停、编辑、删除、导入 / 导出 JSON
- **界面**：跟随系统深浅色，支持左边缘侧滑返回

> 网络开关和 Shell 动作依赖 **root（su）**。没有 root 时应用可以正常运行，但开关类动作会失败。

## 体积

界面使用 framework 原生控件（`View` + 代码布局），不依赖 Compose / AppCompat / Material 组件库。
release 开启 R8 + 资源压缩后，签名 APK 实测 **133 KB**：

| 项 | 大小 |
| --- | --- |
| APK | 135.7 KB |
| dex（未压缩） | 232 KB |
| 资源 `resources.arsc` | 8.2 KB |
| native `.so` | 0 |

对比之前 Compose 版本的 1.06 MB，减少约 87%。整套界面代码（列表、编辑器、三类配置对话框）只占很小的比例，
体积基本就是 Kotlin 标准库 + 协程 + 前台服务用到的 `androidx.core` 通知 API。

## 构建

```bash
# 单元测试
./gradlew :app:testDebugUnitTest

# 调试包
./gradlew :app:assembleDebug

# 签名发布包（需先配置签名信息）
./gradlew :app:assembleRelease
```

### 签名配置

构建脚本按以下顺序寻找签名信息，**任意一种都不需要把密钥提交到仓库**：

1. 环境变量 / CI Secrets：`KEYSTORE_FILE`、`KEYSTORE_PASSWORD`、`KEYSTORE_ALIAS`、`KEYSTORE_KEY_PASSWORD`
2. 根目录 `keystore.properties`（已在 `.gitignore` 中）：

```properties
KEYSTORE_FILE=/absolute/path/to/app.p12
KEYSTORE_PASSWORD=******
KEYSTORE_ALIAS=app
KEYSTORE_KEY_PASSWORD=******
```

`KEYSTORE_ALIAS` 可以省略，脚本会用 `KeyStore` API 自动读取第一个私钥别名。
本地没有签名信息时，`assembleRelease` 产出 `app-release-unsigned.apk`，构建不会失败；
CI 里会设置 `REQUIRE_SIGNING=true`，拿不到密钥直接让流水线失败，不会产出未签名包。

### 版本号

`versionName` / `versionCode` 默认取**北京时间**的构建时刻，无需手改：

| 字段 | 规则 | 示例 |
| --- | --- | --- |
| `versionName` | `yyyy.MM.dd-HHmm` | `2026.12.03-1143` |
| `versionCode` | `yyMMddHH`（单调递增且 < 21 亿） | `26120311` |

CI 会用 `TZ=Asia/Shanghai` 算好这两个值再通过 `APP_VERSION_NAME` / `APP_VERSION_CODE` 传入，保证 APK 文件名与 `versionName` 完全一致。

## CI

`.github/workflows/android.yml` 在 push `main`、打 `v*` tag 或手动触发时：

1. 跑单元测试
2. 用 `KEYSTORE_TOKEN` 从私有仓库 `lieqijun/keystore` 拉取 `app.p12`，**拉不到直接失败**
3. 只构建 **release** 包（R8 + 资源压缩）
4. 校验签名、生成 SHA256、把体积构成写进 job summary
5. 上传 `AutoFlow-<北京时间>.apk` 单个产物
6. 推送 `v*` tag 时自动创建 GitHub Release

需要在仓库 `Settings → Secrets and variables → Actions` 配置：

| Secret | 说明 |
| --- | --- |
| `KEYSTORE_PASSWORD` | p12 的 store password / key password |
| `KEYSTORE_TOKEN` | 有 `lieqijun/keystore` 读权限的 PAT |

下载地址：`Actions` → 对应 run → `Artifacts` → `AutoFlow-<北京时间>`，解压后只有一个签名好的 APK。

## 项目结构

```
app/src/main/java/com/lieqijun/autoflow/
├── Model.kt              规则模型（Schedule / Trigger / Condition / Action）
├── Store.kt              SharedPreferences 持久化 + JSON 序列化（兼容旧版数据）
├── RuleEngine.kt         触发检测、条件求值、重复判断、下一次到点时间（纯逻辑，有单测）
├── DeviceStateProvider.kt 设备状态采集（带缓存，优先读系统设置、少 fork）
├── DeviceActions.kt      动作执行（含应用开关）
├── RootShell.kt          su / sh 命令执行封装
├── AutomationService.kt  前台服务与执行引擎（动作串行 + 冷却 + 自适应轮询）
├── AlarmScheduler.kt     定时规则的精确闹钟 + 到点广播
├── DeviceCatalog.kt      已保存 Wi-Fi / 已安装应用列表
├── BootReceiver.kt       开机自启
├── MainActivity.kt       主界面（规则列表 / 设置 / 规则明细 / 侧滑返回）
├── EditorPage.kt         规则编辑器（一指点选 + 已选项列表）
├── Dialogs.kt            选择弹窗（滑动时间、SSID、应用、延时、Shell、重复）
└── UiKit.kt              视图构建工具（dp、圆角背景、按钮、输入框等）
app/src/main/res/values/        浅色配色与主题
app/src/main/res/values-night/  深色配色与主题（跟随系统）
app/src/test/...          规则引擎单元测试
```

界面全部用 framework 控件以代码构建，深浅色通过 `values-night` 资源自动跟随系统的深色模式切换。

## 权限说明

| 权限 | 用途 |
| --- | --- |
| `ACCESS_WIFI_STATE` / `ACCESS_NETWORK_STATE` | 读取网络状态 |
| `CHANGE_WIFI_STATE` / `CHANGE_NETWORK_STATE` | 切换网络 |
| `FOREGROUND_SERVICE(_SPECIAL_USE)` | 常驻监听 |
| `POST_NOTIFICATIONS` | 前台服务通知（Android 13+） |
| `RECEIVE_BOOT_COMPLETED` | 开机自启 |
| `SCHEDULE_EXACT_ALARM` | 定时规则到点精确触发（Android 12+ 未授权时自动退化为非精确闹钟） |

## License

MIT
