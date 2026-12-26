# 本次同步的离线核验

2026-12-10，在全新独立 checkout 验证当前快照；不修改开发源、不启动原PC服务、不接手机或请求云端。原始本地检查日志留在 checkout 的 `.git/validation/`，不发布含机器绝对路径的日志。

| 检查 | 结果与范围 |
|---|---|
| 冻结源摘要 | 418个复制文件全部符合source-manifest，检查前后相同；20对Web→assets镜像逐字节一致 |
| Android元数据 | cn.lingxi.companion，1.0.28/code64；Manifest SHA256对应冻结输入 |
| JS/Python/PowerShell | 当前新增JS/MJS/CJS全量node --check、Python AST与9个PowerShell文件解析通过 |
| PC最终49项 | 49/49通过，假provider/voice与loopback协议；不调用线上服务 |
| PC基础/配置 | 15/15通过，端口0及隔离临时状态 |
| Python | worker生命周期2/2、在线TTS假网络8/8通过；未加载真实语音模型 |
| Android编译 | 63个当前生产Java文件，JDK21 --release8 + Android35 + 冻结B的只读外部依赖编译通过；有3条旧编译/弃用警告 |
| Android host | ChatSseParserTest、AsrCancellationRegressionTest、WebDiagnosticsTest编译执行通过；不是设备验收，本次没有重跑C1/C2源码块fixture，不能称重新通过225全部断言 |
| 仓库任务板 | 21/21通过，tasks:check通过；看板由工具再生成 |
| 界面图库 | 5张786×393原始PNG逐图目视核对并匹配协调器提供SHA256；README嵌图及原图链接均指向存在的仓库相对路径，图库manifest已去掉本机路径/服务地址 |
| 敏感/大文件 | 新增内容模式扫描无候选密钥/私钥、无禁入运行目录或包体、无>10MB单文件、无新增LFS指针；仍属于静态检查，非普遍无泄露保证 |
| Git字节与空白 | 复制文件的暂存blob与原始SHA256一致；原源码CRLF和既有尾空白保留，默认diff --check会报告这些原始空白，按保留字节规则检查通过；本次编写的文档/元数据另查尾空白 |

Java编译借用本地已存在的SDK/JAR，并未把它们上传；这项通过不证明干净checkout已经有完整依赖。Python TTS测试借用既有虚拟环境中的已安装依赖，测试执行的是此checkout的源文件。`npm` PowerShell适配器首次被系统执行策略拦截，随后使用现有 `npm.cmd` 通过，未更改系统策略或安装工具。

LAN依赖私有TLS状态的测试未跑；手机、真实麦克风、真人听感、云端请求、APK重建/安装和连续长稳均不在本次同步检查范围。候选包已有验证仅作为来源报告摘要，见 [ACCEPTANCE.md](ACCEPTANCE.md)。

图库全部为冻结候选源码在隔离浏览器、演示桥及虚构数据下的真实界面预览。不是生成插图，也不是手机实拍；图2是回复完成态菜单/朗读条，图4是模拟通话UI，不作为云端生成或真实通话成功证据。
