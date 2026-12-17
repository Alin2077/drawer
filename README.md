# 抽屉

一个安卓小工具，解决两件事：**东西放哪了**（寻物）和**到点/到地方提醒我**（自动化），两者联动。

## 装

去 [Releases](https://github.com/Alin2077/drawer/releases) 下最新的 `app-release.apk`，传到手机安装。
首次安装要允许「安装未知来源应用」。

装好后在设置里做两件事：
1. **权限**：通知、定位（选「始终允许」，否则后台读不到 WiFi 名称）、精确闹钟。
2. **后台放行**：小米/华为/OPPO 等系统要在应用设置里开自启动、关电池优化，否则进程被杀后规则不会触发。

## 两个模块

**寻物**
- 一句话录入：`护照 放在 鞋柜上层蓝盒子` 自动拆成物品和位置
- 位置去重：已有位置直接复用照片，相近位置会列出来让你选
- 搜索：物品名、位置名、备注、借用人、拼音首字母（`hz` → 护照）
- 照片绑在位置上：一个盒子拍一次，里面所有东西共用
- 借出标记、位置反查、移动、连续录入

**自动化**
- 触发：时间（只一次 / 每天 / 工作日）、连上某个 WiFi
- 动作：提醒带物品、通知、打开 App
- 联动：提醒里直接写出物品当前位置，例如「出门前带上 / 护照 · 鞋柜 · 上层蓝盒子」；物品已借出则跳过

## 自动更新

启动时（最多每 6 小时）以及设置里的「检查更新」会查 GitHub Releases 的 latest：
发现新版本 → 弹窗 → 下载 APK → 拉起安装。

**前提是每次发布的签名一致**，所以密钥必须长期保管。仓库里不存密钥，走 GitHub Secrets：

| Secret | 内容 |
|---|---|
| `KEYSTORE_BASE64` | keystore 文件的 base64 |
| `KEYSTORE_PASSWORD` | store 密码 |
| `KEY_ALIAS` | 别名 |
| `KEY_PASSWORD` | key 密码 |

没配这些 secret 时构建会退回 debug 签名——能装，但自动更新会因签名不一致而装不上。

## 发版

```bash
git tag v1.0.1 && git push origin v1.0.1
```

打 tag 后 Actions 自动构建并创建 Release，版本号从 tag 推导（`v1.2.3` → versionName `1.2.3`、versionCode `10203`）。
推到 main 只构建、不发 Release。

## 本地开发

界面是单个 HTML 文件，仓库里只有一份：`web/index.html`（由 `webtools/template.html` 生成）。

```bash
# 界面：改 webtools/template.html，然后
cd webtools && npm install && node build.js && node test.js   # 59 项交互测试

# 安卓：需要 JDK 17 + Android SDK（compileSdk 35）
./gradlew assembleRelease
```

`local.properties` 里写 `sdk.dir=你的 SDK 路径`。签名用环境变量 `KEYSTORE_FILE` / `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`。

## 目录

```
web/index.html            界面（assets 唯一来源）
webtools/                 界面构建与测试脚本
app/src/main/java/...     原生层：WebView 容器、相机、通知、闹钟、WiFi 监听、自动更新
```

## 已知限制

- 「打开 App」在后台触发时只能发带按钮的通知（Android 10 起禁止后台直接拉起界面）
- 到某地自动开 WiFi 做不到（系统封锁），自动连指定 WiFi 也做不到
- 到达/离开某地的地理围栏还没做
