# 验收范围与证据索引

状态：2026-12-10，源码 1.0.28/code64 **候选未装**。候选 APK SHA256：`9B121D464574EDFB6CD3519E77236DBB0F4612E2BE2EA9F1D821C13796A0739D`（APK 不入库）。既有实装基线 1.0.27/code63：`0EC1BE590DB10BC6D6DE62B7C5906D83A15EBAA9C93811CED82D1D53B779474D`。本次 GitHub 同步不接设备或请求云端，不把历史结果当现场复验。

## 已有证据与限制

| 层级 | 已有证据 | 不能推出的结论 |
|---|---|---|
| Android 核心 host | 5 类、225 个显式断言检查；C1/C2 为生产源码块 fixture，另有取消、SSE 与日志实现检查 | 不是覆盖率或 Android 全生命周期/极端竞态通过 |
| PC49 最终版 | 49/49 离线回归，独立审查另有 29/29 边界检查；旧尾竖线误删已修复 | 旧 38/38 不作为本次结论；不保证所有语义完美保留 |
| 前端指定 v2 | 独立 host26/26，`call-ui.js` / `appearance.js` 精确哈希已核 | 未替代 WV83 安装后照片明暗、坏图、锁屏、慢速配对实测 |
| 1.0.28 包体 | 签名 v2/v3、对齐、版本与资产摘要核验；DEX 与旧包相同，仅两 JS 资产变化 | 不等于设备体验、真人通话或正式发布验收 |
| 1.0.27 分批观察 | 30分35.310秒观察窗口，四批8次合成 PCM 尝试，4次完整播放/4次打断 | 通话打开合计仅83.992秒，跨8个 App PID；不是连续30分钟通话或同进程泄漏验收 |
| 猫咪离线 fixture | 两轮合法 meow、第二轮非法 JSON、合成失败、provider 失败共4场景，断言符合预期 | 不能关闭真实猫咪第二轮 inactive 失败，不能从 output zero 唯一归因 |

必须保留的未完成项：

- 猫咪 `Second call failed` 对应真实 inactive 断言，原 WS 错误码和失效瞬间 snapshot 未捕获，仍未解决；不能猜成 JSON 或 TTS 根因，也不能用普通角色通过代替。
- 历史一次冷启动 **3.2s 超过 ≤3s 门槛**。上一轮短测 underrun=1，分批观察有三次 FPS=0 及一次15.334样本，未证明全程无卡顿。
- 前端事件仍缺 pair_seq/event_kind；跨请求迟到结果可能误判，已配对重配失败可能退化为超时。v2 只构成有限修复。
- C1–C3 真机完整竞态、弱网全矩阵、同进程长稳、真人识别与听感仍未覆盖。合成 PCM、禁麦和静音播放头检查不等于真人通话。
- 原用户 voice key 没有可靠测试前快照，只恢复可证实角色并重应用现存/默认规则；**不宣称原音色精确恢复**。
- 字幕剥离控制标签后可能保留相邻普通双空格/尾空格；文末 `[a`/`[e`/`[m` 仍可能被视作未闭合控制前缀而抑制。

## 最终 PC49 四文件摘要

| 相对当前工程路径 | SHA256 |
|---|---|
| `server/conversation.cjs` | `1F48AB96938C17D995FC6A414672A41A8DEE9DD595A40CD597787979555EAFC7` |
| `server/display-text.cjs` | `6EB34CFDFCB1C6201F2683F8405BB3E540B2682F62B7D638E8A86628C542A446` |
| `server/test-conversation.cjs` | `B9D953C3925FD24D1082DBB40E7766848F8C92971EE90E1069BED8983AD54A40` |
| `server/test-display-text.cjs` | `19D734AC68465F60B7F38564DFA2591863F1D62BEC5256AF87D76E86BB75E3B3` |

前端 v2：`android/web/call-ui.js` = `D2F15C0B700C2AD4B8BAE574CC571A91CA6D37C69A9F7165A05A2442CCE6734C`；`android/web/appearance.js` = `32537702DE4956CEDE4A1EE43B10DD2E19B931B6B26CEA7ADE1C2C40B23B519C`。

## 本地原证据索引（不随 Git 发布）

下列是原证据根内的相对索引名，不是本仓库可点击文件。原始日志含本机状态，保留在本地；本页仅摘要，不复制日志、账户、端点身份或用户数据。

| 原相对索引 | 用途 |
|---|---|
| `core-v1027-closure-report.md` | 核心225断言与已有设备证据范围 |
| `review-takeover-20261210/takeover-review.md`、`acceptance-matrix.md` | 独立前端v2审查、host26及已知R1/F1 |
| `review-antigravity-20261210/core-incremental-review-report.md` | 最终PC49、29边界及增量独立审查 |
| `v1027-p2-longrun-20261210-150425/REPORT.md` | 30分35秒分批观察及83.992秒实际通话边界 |
| `v1028-candidate-plan-20261210-154520/PLAN.md`、`CAT-OFFLINE-AUDIT.md` | 精确集成计划与猫咪未归因说明 |
| `v1028-build-20261210-214037/REPORT.md`、`publish-source-inventory.json` | 候选包体验证及204项冻结输入 |
| `v1028-meow-fixture-20261210-214409/REPORT.md` | 四个隔离离线meow场景；不等于真实失败复现 |
