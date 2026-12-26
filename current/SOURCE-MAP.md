# 源码映射与冻结依据

本目录把当前 Android B 与 PC A 集成为同一发布工程。`Build-Call.ps1` 和 `Prepare-Call.ps1` 来自 B；`voice/prepare.py` 与 `deploy/` 相对根目录找到的 `android/` 也是 B。这里仅保留 1.0.36 工程所需的源码与归档说明。

| 本目录路径 | 源代号及原相对路径 |
|---|---|
| `android/` | B：`android/`，含 canonical `web/`、打包镜像 `assets/www/`、Java、资源、host 测试与 Pinyin 原生源码 |
| `Build-Call.ps1`、`Prepare-Call.ps1`、`Get-AppVersion.ps1`、`tools/*.py`（校验工具除外） | B：同名路径 |
| `server/`、`voice/`、`deploy/` | A：同名路径；仅代码、离线测试、安全配置示例与已核许可的 ws |

A/B 是发布来源代号，不要求使用发布者的本机目录。A 的历史 `android/` 明确排除。署名、许可和程序默认角色卡保持原有内容；账户、聊天历史、记忆、配对、密钥、私钥、`.runtime/` 和真实本地部署配置不属于快照。

本副本已从导出工具中移除设备序列号、从构建脚本中去除本机路径替换，并同步核对说明和文件摘要。完整映射见 [source-manifest.json](source-manifest.json)：每个文件含源代号、源相对路径、字节数及 SHA256。`current/** -text` 保留冻结源码的原字节；不通过换行转换改变已审摘要。原 1.0.28 快照的 204 项冻结输入中有 203 项按原字节纳入，历史 `deploy/README.md` 改由本目录说明替代；另补齐已审资源、原生源码、许可及依赖 provenance。

构建依据为 `v1028-build-20261210-214037/publish-source-inventory.json`；其摘要写在 manifest。`docs/`、此说明、快照校验器和截图是本次新增整理，不冒充原始开发源。manifest 的 `excluded` 给出已检查但未复制的打包资源/预编译依赖的准确路径、大小、摘要和原因；运行目录等敏感类别不读取、不列内容摘要。

这是当前集成源码与许可资源快照，外部依赖有明确缺口；不是可全量离线构建的软件发行包。

## 1.0.34

来源 G 包含在 1.0.33 提交 `a94800f` 上新增或修改的文件。横屏布局以 `android/web/landscape.*` 为准，`Prepare-Call.ps1` 将其同步至 `assets/www`。模型适配逻辑直接在 `android/assets/www/avatar.js` 中维护。专机准入和退出在 `android/src/cn/lingxi/companion/` 下。PC 管理工具、合成资料测试和设备验收记录单独放在发布目录，不会随手机应用安装。

## 1.0.35

来源 H 基于 1.0.34 提交 `404bb50`。八款样式与切换逻辑位于 `android/web/button-themes.css` 和 `button-themes.js`。准备脚本会将它们与取景脚本同步至 `android/assets/www`。同目录中的 `index.html` 直接加载这些资源。八款与三场景的界面测试见 `tools/check_button_themes.cjs`。开发用来源链接收录在 [1.0.35 说明](docs/1.0.35.md)。独立 APK 的原生程序、模型及语音库沿用 1.0.34。

## 1.0.36

来源 I 基于 1.0.35 提交 `55a50be`。修复 `MainActivity.java` 中窗口关闭与键盘监听的生命周期问题。主机回归入口为 `tools/check_keyboard_lifecycle.py`，语音测试夹具位于 `tools/mobile-host`。所有界面资源沿用来源 H，参见 [本次更新说明](docs/1.0.36.md)。
