# 外部依赖、许可与缺口

Git 不包含完整运行资源；未使用 LFS，也未安装额外工具。此页和 manifest 记录准确遗漏，不能把源码同步称为完整离线可构建。外部下载必须先核许可与下面的摘要；恢复文件只写自己的工作副本，均在忽略规则内。

## 可复现恢复路径

| 资源 | 版本、来源与恢复步骤 | 边界 |
|---|---|---|
| Vosk/JNA Android | `android/assets/private/asr-provenance.json` 固定 Maven URL、版本、整包 SHA256；下载对应 AAR，分别取 `classes.jar` 放 `android/deps/android-asr/vosk.jar`、`jna.jar`，取 `jni/arm64-v8a/*.so` 放 `android/lib/arm64-v8a/` | 本次未下载；逐目标文件仍需与 manifest 的 excluded SHA256 一致 |
| OkHttp/Okio | `online-tts-provenance.json` 固定 URL、4.12.0/3.6.0 与 SHA256，下载 JAR 改为 `android/deps/android-online-tts/okhttp.jar`、`okio-jvm.jar` | 保留 `licenses/online/` 原许可 |
| Kotlin/sherpa Android | `tts-provenance.json` 固定 Kotlin Maven URL/1.9.0；sherpa 1.12.21 AAR 整包摘要亦在该文件，取 `classes.jar` 为 `android/deps/android-tts/sherpa.jar`、arm64 `.so` 至 `android/lib/arm64-v8a/` | sherpa 原始 AAR 的准确下载 URL 未在冻结 metadata 记录，需从对应官方发布核实，当前不能保证一键恢复该缺口 |
| Pinyin 原生库 | 已含 Apache-2.0 源码、通知与字典；按 `android/native/pinyin/UPSTREAM.md` 用自己的 Android NDK/CMake/Ninja 编译，再将结果放 `android/lib/arm64-v8a/liblingxi_pinyin.so` | 重编译结果不保证与候选 `.so` 字节相同；目标摘要见下表 |
| Vosk 中文模型 | `asr-provenance.json` 中固定官方 ZIP URL、大小43898754与 SHA256，存 `android/assets/private/vosk-model-small-cn-0.22.zip` | PC `voice/prepare.py` 校验再解包到 `voice/models` |
| Kokoro 模型 | `tts-provenance.json` 给出官方 v1.1 tar.bz2 URL及公开摘要，以及本地 `kokoro-model.zip` 摘要 | ZIP **150934853 bytes，超过100MB**。从 tar.bz2重压缩不保证同摘要；原 ZIP 的打包配方未冻结，`voice/prepare.py` 要求该精确 ZIP，故完整 PC 准备链仍有缺口，不伪称一键可复现 |
| SenseVoice（PC可选） | `voice/install_sensevoice.py` 固定上游文件与摘要；依 `-EnhancedAsr` 流程准备 | 未下载，不纳入本次测试或稳定性结论 |
| Python PC 依赖 | `voice/requirements.txt` 固定版本，用 Python3.12+ 的 venv 与 PyPI 准备；PyAV19.0.2、edge-tts7.3.1等按原许可使用 | 未复制 `.venv/`、`voice/deps/`；requirements 未锁定所有传递依赖，跨机器解析不保证逐字节重现 |
| Node ws | 已随源码保存8.22.1、`server/dependency-provenance.json` 与 MIT LICENSE | 无需下载 node_modules |
| MediaPipe 手势 | `android/assets/www/hand/SOURCES.txt` 给出 Tasks Vision0.10.3 jsdelivr路径和 Hand Landmarker float16/1 固定资源URL；按原相对目录恢复 | 二进制模型按任务约定排除；runtime未附完整再分发通知，本次一并排除，仅保留来源 |
| YOLOX-S | `yolox_s.onnx` 原摘要在下表，原 `licenses/vision/YOLOX-Apache-2.0.txt` 保留 | 具体ONNX导出配方/上游精确文件未记录，不能保证从名称重建同字节；本次不下载、不承诺视觉能力可直接运行 |
| Cubism Core | `vendor/CUBISM-CORE-PROVENANCE.json` 固定官方SDK5-r.5 ZIP URL与整包摘要，`tools/import_oliya.py` 另有精确Core摘要 | 专有运行库未再分发；由使用者按官方SDK许可取得对应Core后校验 excluded 中精确文件摘要 |
| Oliya模型 | `models/Oliya/SOURCE.md` 给出原发布页与v1.0.0 ZIP SHA256；本项目 `tools/import_oliya.py` 可从经校验发布包提取四文件和Core | 本地打包信息未附明确再分发授权文本，故模型不新增入库；先自行核上游授权。import工具会同时覆盖Core许可/provenance，执行后不能仍声称快照所有文件不变 |
| 音频/ASR fixture | 文件路径、大小与摘要列于下表 | 没有逐项冻结原始采集/生成配方与可再分发许可，不上传；原样复原需合法原件，不能将生成替代物称为同一音频 |

## 已入库资产的来源与许可

- `model/`：jupiterbjy / Cyannyan，CC BY-SA4.0，保留 LICENSE 与 UPSTREAM-README；既有项目增加表情注册，详见 credits。
- `models/Hiyori`、`Haru`、`Tororo`：Live2D官方示例，保留原声明、来源与变更说明；适用各自素材/角色条款，不能当作MIT或CC资产。Hiyori/Haru已按既有项目配置去除原配音引用，非本次新增修改。
- `models/DeepSeekChanQ`：上善无形、ZipZipPipe、氵六青，来源固定 `A8Chann/dsh-pet-live2d` 的 `b313f4a200331101df4aaadcd6f14f5e63d693d9`；CC BY-NC-SA4.0，限非商业、署名及相同方式共享。
- PixiJS6.5.10 / pixi-live2d-display0.4.0：MIT，保留原 LICENSE。未把专有 Cubism Core 改写成 MIT。
- Pinyin源码/字典：固定LineageOS镜像提交与AOSP兼容改动见 `android/native/pinyin/UPSTREAM.md`；Apache-2.0通知在 `licenses/ime/`。
- 语音组件许可、EdgeToken对应LGPL源码、模型原许可保留在 `android/assets/www/licenses/`。完整角色署名入口为 `android/assets/www/credits.html`。

项目未附统一许可证；此同步不替所有项目源码或第三方资产重新授予许可。截图及包含的角色也继续受各自原许可约束。历史模块和原许可文件完整保留。

## 精确未复制文件

以下路径均相对相应来源根（B=Android，A=PC）；SHA256对应本地冻结原件。`deploy/README.md`只是旧文档，由相对路径新说明替代，不是运行依赖。

| 来源/相对路径 | bytes | SHA256 |
|---|---:|---|
| B/`android/assets/private/asr-fixture.pcm` | 274176 | `1EA91C61B536D85BB4E1B581A7E22B63581B69E5AA8F745C497A1F0B716EE71B` |
| B/`android/assets/private/kokoro-model.zip` | 150934853 | `2189FE71AD525FC08FD8B2AE83E7D2353635C0235BCF8B5DFC757BC52262341E` |
| B/`android/assets/private/vosk-model-small-cn-0.22.zip` | 43898754 | `3AF8B0E7E0F835AE9D414CE5DF580237A3CFB08D586C9FBBB0F7FF29AD5B14BA` |
| B/`android/assets/private/yolox_s.onnx` | 35858002 | `C5C2D13E59AE883E6AF3B45DAEA64AF4833A4951C92D116EC270D9DDBE998063` |
| B/`android/assets/www/audio/cyannyan.mp3` | 51408 | `549C5055EE809F1C91C3FB48B808260FA51836A772C41E9E659BB66FFC7163DB` |
| B/`android/assets/www/audio/deepseek-chan-preview.wav` | 197804 | `9FE3BD1C705024B0584A8344BF7D89851ABBC2E6A82F019530FC9DCC7D869FCE` |
| B/`android/assets/www/audio/gentle.mp3` | 66096 | `B56872B6325C4FE5625370DB2222B8F73A0F250CC8439025E453855E93A27AB0` |
| B/`android/assets/www/audio/girl.mp3` | 62352 | `50E085BDDC8777C200CCD92E76F44161409311772948C609971D541EE590B017` |
| B/`android/assets/www/audio/haru.mp3` | 65952 | `DF2DA6572CD7EB552BFF7F99FFAFEB72BE67FC7B2E42D4954BA6576F9D1EEC87` |
| B/`android/assets/www/audio/hiyori.mp3` | 63648 | `D922DBBD7D7600EA21975A4EFB590DA1B5D1CCB6088DE0F5F9E919EFE81EE2B8` |
| B/`android/assets/www/audio/soft.mp3` | 64080 | `256BF7571181571C33B3FD010F19A168DF0F8A4F830FDDD178F74DB1DA018616` |
| B/`android/assets/www/audio/tororo.wav` | 60044 | `5D1C4BAC02BD93A2531072DBBFBFF4813D53E6761C2C9D2A801B31A96F4CC5D2` |
| B/`android/assets/www/hand/hand_landmarker.task` | 7819105 | `FBC2A30080C3C557093B5DDFC334698132EB341044CCEE322CCF8BCF3607CDE1` |
| B/`android/assets/www/hand/vision_bundle.mjs` | 881037 | `A229FF5BD4B6CF330E87B3CE63B84610767C5521D365B9B4A2CADB011F885B0C` |
| B/`android/assets/www/hand/wasm/vision_wasm_internal.js` | 205745 | `6A73602A14484297690E69D716E683341B62A5FDE8F5DEBDE78DE2651CB69BBE` |
| B/`android/assets/www/hand/wasm/vision_wasm_internal.wasm` | 8689767 | `3431F70071F3980BF13E638551E9BB333335223E35542EE768DB06501F7A26F2` |
| B/`android/assets/www/hand/wasm/vision_wasm_nosimd_internal.js` | 205752 | `ECE9AC1F41B93340B08682514CA291431FF7084C858CAF6455E65B0C6C3EB717` |
| B/`android/assets/www/hand/wasm/vision_wasm_nosimd_internal.wasm` | 8554370 | `4D54739714DB6B3D0FBDD0608C2824C4CCCEAAF279AA4BA160F2EAB2663B30F2` |
| B/`android/assets/www/models/Oliya/dragon-working.2048/texture_00.png` | 2197633 | `D05DB97760B0E10E3DD2D825E614A6614FE7E483E2BED7136C633618E5A43D94` |
| B/`android/assets/www/models/Oliya/dragon-working.cdi3.json` | 2337 | `CD0AC375EAAA0101E87EB86C88C824F867F521EC3F7BA524D8B07E197CEB2817` |
| B/`android/assets/www/models/Oliya/dragon-working.moc3` | 54656 | `624CF8477C25A2C95121B8822AB9686A3A28FE84150D0A037C5DA079D36A34D6` |
| B/`android/assets/www/models/Oliya/dragon-working.model3.json` | 336 | `B18196B004FC7943E97FFD26B614E75B9529C909F1A9D7560C0C26C0E93468B3` |
| B/`android/assets/www/vendor/live2dcubismcore.min.js` | 228042 | `8741F739779B5D5210872BD3D7D99F0F1E56E6C87409E7D26D6BB4B80AA1EF47` |
| B/`android/deps/android-asr/jna.jar` | 220845 | `3B5492E8705F68F42AAFBA29D5909326CA7E6E17FCE1063CBA72BE70131A4710` |
| B/`android/deps/android-asr/vosk.jar` | 17718 | `2B04ACAA7D098A6485422A787058722B0118D87AFB8055240177FC0D65D980E1` |
| B/`android/deps/android-online-tts/okhttp.jar` | 789531 | `B1050081B14BB7A3A7E55A4D3EF01B5DCFABC453B4573A4FC019767191D5F4E0` |
| B/`android/deps/android-online-tts/okio-jvm.jar` | 359580 | `67543F0736FC422AE927ED0E504B98BC5E269FDA0D3500579337CB713DA28412` |
| B/`android/deps/android-tts/kotlin-stdlib.jar` | 1708006 | `35AEFFBE2DB5AA446072CEE50FCEE48B7FA9E2FC51CA37C0CC7D7D0BC39D952E` |
| B/`android/deps/android-tts/sherpa.jar` | 204116 | `E5BF56FA6A90FE3A4B013D8C39B136D39EE9791FEB1172AF2001B5CD29304843` |
| B/`android/lib/arm64-v8a/libjnidispatch.so` | 176520 | `ABC26E994517BCAA3309ACDB0A27373864086C7569C89D3087B8626FADA9EF06` |
| B/`android/lib/arm64-v8a/liblingxi_pinyin.so` | 78384 | `B4CEBE462731ABB36A88BAA26A1A6372AAF2D651E65868042C969DB7340AE8DC` |
| B/`android/lib/arm64-v8a/libonnxruntime.so` | 15988232 | `C7C0E6B0F9C364A4DF4BFC9A3A3576B691899E96F4D9BEB60F3B3A7CE4BF572C` |
| B/`android/lib/arm64-v8a/libsherpa-onnx-c-api.so` | 4298560 | `3CD02E5C2123404231E8A31F775554FF6F03122F55D1792E63672ADCDA66D73D` |
| B/`android/lib/arm64-v8a/libsherpa-onnx-cxx-api.so` | 390808 | `5AAD14D954A8A85C09E606CE4609D49A27B5BA1B69B9C3F3AD9FBBA370A0433A` |
| B/`android/lib/arm64-v8a/libsherpa-onnx-jni.so` | 4600232 | `50F67E90D4D95B03CC11C35FFD09CB097028406DA28682811D9ED2F18B343309` |
| B/`android/lib/arm64-v8a/libvosk.so` | 10042800 | `06965EBB4E5EB3A9E4A815755E178D9553392E3FE8D3D368AC46952AD3694173` |
| A/`deploy/README.md` | 4799 | `BECBBDB23D4F9978279CF0D98FB7726DF4A1727690E5370046AAA41AF701935E` |
