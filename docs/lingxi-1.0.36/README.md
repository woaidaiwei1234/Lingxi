# 灵犀 1.0.36 · 真机图册与构建记录

[返回首页](../../README.md)　·　[1.0.36 源码](../../current/README.md)　·　[按键原型和 GitHub 参考图](../../current/docs/1.0.35.md)　·　[图片 SHA-256](SHA256SUMS.txt)

## 在 MIX 2S 上使用

点右上角的月亮，沿弧线依次找到「角色」「取景」「更多」。点「更多 → 按键样式」可直接换一套按键，也可以从「设置 → 外观」进入。切换后点「完成」，回到常驻页即可试用。

[![星轨展开后，角色、取景和更多三个按钮沿弧线排列](images/orbit.png)](images/orbit.png)

| 常用操作 | 真机原图 |
| --- | --- |
| 从时钟进入通话或打字，打字页点左上角时钟返回 | [C 常驻](images/ambient.png) · [A 通话](images/call.png) · [B 打字](images/chat.png) |
| 选择全局按键样式，按需隐藏辅助键外框 | [八款按键](images/buttons.png) |
| 单指移动，双指或滑杆缩放，点「全貌」复位，再点「保存」 | [取景示例 · 158%](images/framing.png) |

取景范围为 50% 至 260%。原猫耳角色只画到大腿，缩小后也只显示素材里已有的部分。要看全身站姿，可选 Hiyori 或 Haru。

### 八款按键在三个场景中的效果

每行是一套样式，从左到右依次为常驻、通话、打字。首行星轨是默认样式。点图可放大查看 24 个组合。

[![星轨、随身听、玻璃、掌机、线条、奶油、斜切、手绘的三场景对照](images/styles.png)](images/styles.png)

六张原图均为 2160 × 1080。对照图由同批真机截图汇排而成。2026 年 12 月 23 日，MIX 2S 在 Android 10、系统 WebView 83 上加载 1.0.36 正式包内的页面、Live2D 模型和图标。测试页面使用隔离存储，账号、对话、通话和电量为模拟数据。

## 验证范围

| 项目 | 已有记录 |
| --- | --- |
| 安装与窗口 | 独立版升级到 1.0.36 / 72，原版 1.0.32 保留。销毁窗口后补发三次旧布局回调，均正常返回。[修复说明](../../current/docs/1.0.36.md) |
| 界面 | 真机检查八款按键和三个场景，重建 WebView 后保留选择。通话返回保留输入草稿，取景可移动、缩放、保存和复位。 |
| 通话 | 七项真机固定样本覆盖串行处理、资料边界、通话配置、本机识别、模拟回复、轻声端点和离线合成。离线合成仍慢，约 3.65 秒的音频耗时 24.18 秒。真人发音、真实账号联网回复和音色听感尚未验证。 |
| 专机 | 在三键导航下验证本机管理员退出、USB 解除和限时回退。按配置重启回 MIUI，手机退出或重启后可能保留三键。实际拔线和重启未测试。[机制说明](../../current/docs/1.0.34.md) |
| 源码与正式包 | 2026 年 12 月 24 日复查 497 个文件、25 组网页镜像、36 项外置依赖。装配依赖后的源码与本地正式包中 248 个资源和原生库文件逐字节相同，其中含 7 个 arm64-v8a 库。 |
| 干净副本重建 | 按下方步骤恢复外置依赖并重建未签名独立版。跳过签名元数据，比较解压后的内容，256 个文件全部相同。签名、压缩方式与时间戳不参与比较。 |

本目录记录 1.0.36 源码快照和配套图册。[源码清单](../../current/source-manifest.json) 的 `release` 字段记录应用 ID、版本码、正式包和证书摘要。`excluded` 记录外置文件。源码、图册和说明可在本仓库核对，手机身份、运行数据、签名材料和专机管理工具保留在本地。

## 构建独立版

在仓库根目录打开 PowerShell 7.2 或更新版本。仅核验源码时，使用 Python 3.10 或更新版本运行下列命令即可。

```powershell
python -B current/tools/check_snapshot.py
```

完整构建还需要本地 Android 资源归档和配有 `tools.json` 的工具链。工具链使用 JDK 21、Android SDK Platform 35 和 Build Tools 35.0.0。各字段见 [工具链说明](../../current/docs/1.0.33.md)。输入归档和工具链的绝对路径。建议在干净的工作副本里执行。

```powershell
$ErrorActionPreference = 'Stop'
$archive = Read-Host '本地 Android 资源 ZIP 路径'
$kit = Read-Host '含 tools.json 的工具链目录'
$tools = Get-Content (Join-Path $kit 'tools.json') -Raw | ConvertFrom-Json
Set-Location current
& $tools.python -B tools/restore_android_assets.py $archive
if ($LASTEXITCODE) { throw '外置资源恢复失败' }
& $tools.python -B tools/check_snapshot.py --external
if ($LASTEXITCODE) { throw '源码或依赖不符' }
.\Build-Call.ps1 -Release -SideBySide -ToolchainRoot $kit
$apk = 'outputs\lingxi-android-v1.0.36-next-release-unsigned.apk'
& $tools.python -B tools/check_android_release.py $apk --variant next --build-tools $tools.buildTools
if ($LASTEXITCODE) { throw '独立版核验失败' }
```

这一步产出未签名的独立包。覆盖已安装的独立版需要沿用原独立版证书。仅运行应用无需开启专机。配套管理器及恢复说明随本地交付目录保存。

### 离线回归

在 `current/` 设置 `JAVA_HOME` 指向 JDK，`LINGXI_JSON_JAR` 指向测试用的 org.json 20240303。界面测试需 Node.js、Playwright 与 Chromium 或 Chrome，可分别设置 `LINGXI_PLAYWRIGHT` 和 `LINGXI_BROWSER` 指定模块和浏览器路径。

```powershell
python -B tools/check_keyboard_lifecycle.py
python -B tools/run_mobile_tests.py
node tools/check_mobile_ui.cjs
node tools/check_button_themes.cjs
```

页面测试使用离线模拟数据，覆盖 786 × 393、640 × 360、960 × 480 和 568 × 320 四种尺寸。根目录的 `npm test` 单独检查任务看板。

## 版本记录

从 [1.0.28 浏览器预览](../../current/docs/images/manifest.json) 到本版的源码记录按时间排列。

| 版本 | 变化 |
| --- | --- |
| [1.0.29](../../current/docs/1.0.29.md) | 通话记录选项、陪伴反馈与故障恢复 |
| [1.0.30](../../current/docs/1.0.30.md) | 桌边互动、猜拳与本机熟悉度 |
| [1.0.32](../../current/docs/1.0.32.md) | 手机语音识别、直连对话与共用朗读 |
| [1.0.33](../../current/docs/1.0.33.md) | 独立应用身份、通话上下文与隐私选项 |
| [1.0.34](../../current/docs/1.0.34.md) | 三个横屏场景、分角色取景与专机退出 |
| [1.0.35](../../current/docs/1.0.35.md) | 八款可切换按键，默认星轨 |
| [1.0.36](../../current/docs/1.0.36.md) | 修复窗口销毁后的键盘回调，补充回归测试 |
