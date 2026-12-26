# 灵犀 1.0.36 · MIX 2S 横屏

安装文件为 `Lingxi-1.0.36.apk`，桌面显示「灵犀新版」。包名 `cn.lingxi.companion.next` 与 1.0.35 一致，可以覆盖更新。原版 `cn.lingxi.companion` 使用独立的数据和签名。新安装仍需用户自己创建本机账号、配置 AI 连接。

登录后默认使用「星轨」。点月亮展开角色、取景和更多。进入「更多 → 设置 → 外观 → 按键样式」即可切换八款按钮。工具标题旁也有按键样式入口。选择自动保存在本机，在常驻、通话和打字时共用。

点「聊一会儿」打开通话准备页，点「打字」进入分栏聊天。取景支持拖动、双指缩放和全貌复位，按角色及场景分别保存。取景不会扩展原模型没有绘制的部分。

[本版说明与窗口修复](docs/1.0.36.md) · [八款按键和构建说明](docs/1.0.35.md) · [三场景与专机机制](docs/1.0.34.md) · [上版通话、隐私和签名备份](docs/1.0.33.md) · [构建入口](Build-Call.ps1) · [资源恢复](tools/restore_android_assets.py) · [源码核验](tools/check_snapshot.py)

在 `current` 运行 `Build-Call.ps1 -Release -SideBySide` 并指定配套工具链，使用已有新版证书签署。正式版排除所有测试入口。手机 APK 不申请 root，不作为系统桌面，不在开机时开启专机。此源码快照不含 Windows 管理工具或签名文件。

<details>
<summary>历史版本与旧 PC 部署记录（保留原文，仅供追溯）</summary>

# 灵犀 1.0.32 · 手机直连语音

手机联网后，使用已有的 DeepSeek 连接即可通话。朗读和通话共用角色音色，未设置联网识别时默认在手机上识别语音。详见[语音说明与验证范围](docs/1.0.32.md)。下方旧版本的电脑配对和启动说明不再适用于本版。

---

# 灵犀 1.0.30 · 桌边互动

MIX 2S 已安装 Android 1.0.30 / code66。陪伴和桌搭界面增加双人猜拳、角色自主动作、招呼与互动记忆。[体验说明与验证范围](docs/1.0.30.md)。电脑通话服务未切换。

---

# 灵犀 1.0.29 · MIX 2S 测试版

Android 1.0.29 / code65 已保留数据覆盖安装，PC 修改只完成离线测试，未切换服务。详见[本次改动、验证和已知限制](docs/1.0.29.md)。以下为 1.0.28 基线说明，截图、验收表及冻结清单描述的是旧版本。

---

# 灵犀当前集成工程 · 1.0.28 / code64 候选

Android 代码、PC 通话服务与测试的独立发布快照。1.0.28 已构建并核对包体，**未安装，未完成正式验收**。设备证据仍属于 1.0.27/code63。来源与文件摘要见 [SOURCE-MAP.md](SOURCE-MAP.md) 和 [source-manifest.json](source-manifest.json)，依赖缺口见 [DEPENDENCIES.md](docs/DEPENDENCIES.md)。

## 架构与能力

```text
Android Java + WebView / Live2D
  ├─ 角色、文字聊天、SSE 增量、播放口型、手势/外观界面
  └─ 通话 USB / 配对 TLS LAN
       → PC Node 会话与取消控制
       → Python Vosk / 可选 SenseVoice → 现有 DeepSeek
       → 微软在线 TTS / 猫咪样音 → 有界 PCM → Android AudioTrack
```

普通朗读按现有人格与声音配置；猫咪为独立 meow 路径。PC 字幕清洗只改显示字段，内部 history 和 TTS 保留原文。UI v2 修复配对等待状态及照片回调边界，但请求关联和 WebView83 实机验证仍有范围限制。网关历史模块不代表真实物联网动作已闭环验收。

## Android 构建

这是直接调用 Android 工具链的 PowerShell 工程，**不使用 Gradle**。前提：Windows PowerShell、Python 3.12+、JDK 21.0.13、Android API35-ext15 jar、Build Tools 35；先按依赖清单恢复 JAR、arm64 原生库、模型及受各自许可约束的运行资产。

原构建脚本保留字节：`-ToolchainRoot` 指向含 `tools.json` 的目录，JSON 需提供 `jdk`、`androidJar`、`buildTools`。脚本中 normalize 步骤仍写有发布者机器的 Python 绝对路径，换机器必须在自己的工作副本把这一行替换为 Python 3.12+ 的位置。缺失资源不会被构建脚本自动下载，缺 Core/模型时即使能打包也不能据此宣称运行完整。

依赖就绪并完成上述本地工具路径配置后，从本目录执行：

```powershell
.\Build-Call.ps1 -ToolchainRoot 'E:\android-toolchain' -BuildDirectory 'build-local-unique' -OutputDirectory 'outputs-local-unique' -Release
```

`-Release` 且不传签名库时生成 unsigned APK，并去除调试/仪器入口；不是冻结候选的原开发签名构建。自行签名不能保证覆盖已安装应用。**本仓库没有签名私钥，不含 APK，本次同步没有安装。**

`Get-AppVersion.ps1` 从 Manifest 读版本；`Prepare-Call.ps1` 只同步 20 对 canonical Web→assets 镜像，不迁移 Java 或重写 Manifest。构建会修改本地 assets 镜像，建议在自己的独立副本运行。不要把旧根目录 `lingxi-android/Build-Android.ps1` 用于此工程。

## PC 服务准备与启动

使用 Node.js 20+、Python 3.12+ 和 PowerShell 7。`server/vendor/ws` 随源码附 MIT 原许可，不需要 npm install；Python 依赖固定在 `voice/requirements.txt`。新机器部署未经过完整验收。

1. 按 [依赖说明](docs/DEPENDENCIES.md) 恢复 `android/assets/private` 的语音模型包（需摘要一致），模型不由 Git 提供。
2. 将 `deploy/server.example.json` 复制为本机忽略的 `deploy/server.local.json`，设置 `basePythonExecutable`、`pythonExecutable` 和 `nodeExecutable`；模型与运行目录可沿示例相对路径。
3. 以下准备命令会联网下载固定 Python 依赖；本次同步未运行。可选 `-EnhancedAsr` 会额外下载固定 SenseVoice 模型。

```powershell
pwsh -File deploy/Setup-PreparedVoice.ps1
pwsh -File deploy/Check-PreparedServer.ps1
pwsh -File deploy/Start-PreparedServer.ps1
# 停止自己由上述入口启动的服务
pwsh -File deploy/Stop-PreparedServer.ps1
```

启动入口默认检查本地 18092 端口占用，不应覆盖正在使用的服务。首次配对可在本机运行 `deploy/Open-PreparedControl.ps1`；控制页包含管理能力，勿截图或共享。LAN 需单独建立本机身份/证书与限定网络配置，此快照不携带现用身份，也不把示例当作已就绪的 LAN 部署。普通通话识别在本机完成，识别文本发送给现有 DeepSeek，待朗读片段发送给在线 TTS；配置密钥由应用会话提供，不写入 Git。

## 离线检查

从仓库根执行 `npm test`、`npm run tasks:check`。从本目录可执行：

```powershell
python -B tools/check_snapshot.py
node --test server/test-display-text.cjs server/test-conversation.cjs server/test-streaming.cjs server/test-voice.cjs server/test-audio-window.cjs
python -B -m unittest discover -s voice -p test_worker_lifecycle.py
# 已准备 Python 依赖时；测试使用生成音频与假网络
python -B -m unittest discover -s voice -p test_online_tts.py
```

这些测试不代表手机、真人听感或云端性能验收。`server/test-lan.cjs` 需要本机私有 TLS 状态，干净 checkout 不具备，不能算已通过。完整当前边界和历史审查索引见 [ACCEPTANCE.md](docs/ACCEPTANCE.md)；本次同步核验结果见 [VALIDATION.md](docs/VALIDATION.md)。

</details>
