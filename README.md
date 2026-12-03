# AutoFlow · 自动化引擎

一个轻量的 Android 网络自动化工具：**当触发事件发生 → 如果条件成立 → 就执行动作**。
典型的用法是「离开公司 Wi-Fi 后自动打开移动数据」「到家连上家里的 SSID 就关掉移动数据」。

<p align="left">
  <img alt="minSdk" src="https://img.shields.io/badge/minSdk-24-4a86e8" />
  <img alt="targetSdk" src="https://img.shields.io/badge/targetSdk-35-4a86e8" />
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.0.21-7f52ff" />
</p>

## 功能

- **触发器（当）**：Wi-Fi 连接 / 断开、移动数据连接 / 断开、连接到指定 SSID、单点定时
- **条件（如果）**：Wi-Fi 状态、SSID（是 / 不是）、移动数据开关、时间段（支持星期与跨零点）
- **动作（就）**：Wi-Fi 开关、移动数据开关、打开指定应用、Shell 命令（可选 Root）
- **常驻监听**：前台服务 + 开机自启 + 电池优化白名单引导
- **规则管理**：启停、编辑、删除、导入 / 导出 JSON、运行日志

> 网络开关和 Shell 动作依赖 **root（su）**。没有 root 时应用可以正常运行与记录日志，但开关类动作会失败。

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
没有提供签名信息时，`assembleRelease` 产出 `app-release-unsigned.apk`，构建不会失败。

## CI

`.github/workflows/android.yml` 在每次 push / PR / 打 tag 时：

1. 跑单元测试
2. 用 `KEYSTORE_TOKEN` 从私有仓库 `lieqijun/keystore` 拉取 `app.p12`（拿不到则降级为未签名包，并给出 warning）
3. 构建 debug + release APK
4. 校验签名、生成 SHA256、上传 artifact
5. 推送 `v*` tag 时自动创建 GitHub Release

需要在仓库 `Settings → Secrets and variables → Actions` 配置：

| Secret | 说明 |
| --- | --- |
| `KEYSTORE_PASSWORD` | p12 的 store password / key password |
| `KEYSTORE_TOKEN` | 有 `lieqijun/keystore` 读权限的 PAT |

下载地址：`Actions` → 对应 run → `Artifacts` → `AutoFlow-<run_number>`。

## 项目结构

```
app/src/main/java/com/lieqijun/autoflow/
├── Model.kt              规则模型（Trigger / Condition / Action）
├── Store.kt              SharedPreferences 持久化 + JSON 序列化
├── RuleEngine.kt         触发检测与条件求值（纯逻辑，有单测）
├── DeviceStateProvider.kt 设备状态采集（带缓存，避免频繁 fork）
├── DeviceActions.kt      动作执行
├── RootShell.kt          su / sh 命令执行封装
├── AutomationService.kt  前台服务与轮询引擎
├── BootReceiver.kt       开机自启
└── UI.kt                 Jetpack Compose 界面
app/src/test/...          规则引擎单元测试
```

## 权限说明

| 权限 | 用途 |
| --- | --- |
| `ACCESS_WIFI_STATE` / `ACCESS_NETWORK_STATE` | 读取网络状态 |
| `CHANGE_WIFI_STATE` / `CHANGE_NETWORK_STATE` | 切换网络 |
| `FOREGROUND_SERVICE(_SPECIAL_USE)` | 常驻监听 |
| `POST_NOTIFICATIONS` | 前台服务通知（Android 13+） |
| `RECEIVE_BOOT_COMPLETED` | 开机自启 |

## License

MIT
