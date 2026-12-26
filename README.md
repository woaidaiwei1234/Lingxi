# 灵犀 · MIX 2S 横屏陪伴

**Android 1.0.36 · 版本码 72**　[当前源码](current/README.md)　·　[本版变更](current/docs/1.0.36.md)　·　[八款按键对照](docs/lingxi-1.0.36/images/styles.png)　·　[真机记录与复查方法](docs/lingxi-1.0.36/README.md)

灵犀把 Live2D 角色和时钟放在同一块横屏上。点「聊一会儿」进入通话准备页，点「打字」打开分栏聊天。默认使用 **星轨**，轻点右上角的月亮就能换角色、调取景或展开更多工具。

[![C 常驻 · 星轨，左侧为时钟与两个常用入口，右侧为角色](docs/lingxi-1.0.36/images/ambient.png)](docs/lingxi-1.0.36/images/ambient.png)

| A 通话 · 角色居中，字幕和操作键在下方 | B 打字 · 左侧角色，右侧消息与输入框 |
| --- | --- |
| [![模拟通话，带静音、打断和挂断键](docs/lingxi-1.0.36/images/call.png)](docs/lingxi-1.0.36/images/call.png) | [![分栏聊天，使用预览用户和模拟消息](docs/lingxi-1.0.36/images/chat.png)](docs/lingxi-1.0.36/images/chat.png) |

以上为 2026 年 12 月 23 日在小米 MIX 2S 上截取的 1.0.36 界面。系统 WebView 83 加载正式包资源，账号、消息和通话使用隔离测试数据。点击图片可查看 2160 × 1080 原图。

## 按键和取景

| [设置 → 外观 → 按键样式](docs/lingxi-1.0.36/images/buttons.png) | [月亮 → 取景](docs/lingxi-1.0.36/images/orbit.png) |
| --- | --- |
| [![八款按键，当前选中星轨](docs/lingxi-1.0.36/images/buttons.png)](docs/lingxi-1.0.36/images/buttons.png) | [![取景面板，示例缩放至 158%](docs/lingxi-1.0.36/images/framing.png)](docs/lingxi-1.0.36/images/framing.png) |

- **按键**可以选星轨、随身听、玻璃、掌机、线条、奶油、斜切或手绘。轻点即保存，三个场景共用。[查看各款入口与 GitHub 设计参考](current/docs/1.0.35.md)。
- **取景**支持单指拖动、双指缩放和滑杆调节。点「全貌」显示原素材的完整范围，点「保存」后按角色和场景分别记住。可选六个角色，每个角色都能单独调整三个场景。
- **语音**由手机直连，通话需要配置 DeepSeek。默认在手机上识别语音，在线朗读会发送待合成文字。拨号前可选择是否带上近期聊天。[查看数据去向](current/docs/1.0.33.md)。

## 源码范围

本快照对应 Android 1.0.36（版本码 72）。保留当前工程、图册、组件来源和许可说明。仅提供源码，未附 APK、个人运行数据、设备管理工具、签名私钥或旧仓库提交历史。

- [当前工程](current/README.md) 包含 Android 源码、PC 侧配套项目和版本记录。
- [构建步骤](docs/lingxi-1.0.36/README.md#构建独立版) 说明工具链要求。完整构建还需 36 项外部 Android 依赖，参见 [资源来源和许可](current/docs/DEPENDENCIES.md)。
- [文件清单](current/source-manifest.json) 记录源码字节数和 SHA-256。设备信息已从导出脚本移除。仅导出模型包时无需连接手机，明确要求推送到设备时请指定自己的设备序列号。
- [真机图册](docs/lingxi-1.0.36/README.md) 使用隔离测试数据。角色素材、模型和第三方组件各自沿用原有许可。

在根目录运行以下命令即可离线核对源码。它不构建 APK，也不连接设备。

```powershell
python -B current/tools/check_snapshot.py
```
