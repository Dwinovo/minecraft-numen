# 本地开发与发布

源码：`D:\Work\Program\MC\minecraft-numen`。

远端：`https://github.com/Euler-lne/minecraft-numen`；本地分支：`codex/shared-companions-1.20.1`。公开聊天、语音和受伤击退修复在该分支维护；发布包对应的源码提交见包内 `release.json`。没有创建远端 Release 或更改上游版本号。

语音工具源码：`D:\Work\Program\MC\Numen-voice\numen_voice`。旧 `legacy\friend_voice` 和旧 `legacy\releases\MCFriendVoice` 保留用于 Player2 方案，不用于 Numen。

## 构建模组

在源码目录运行，使用 JDK 17：

```powershell
$env:JAVA_HOME='D:\Application\JAVA\jdk-17'
$env:JDK_JAVA_OPTIONS='-Dfile.encoding=UTF-8'
.\gradlew.bat --no-daemon --gradle-user-home D:/Work/Program/MC/Numen-voice/build/gradle-cache datagenAll
.\gradlew.bat --no-daemon --gradle-user-home D:/Work/Program/MC/Numen-voice/build/gradle-cache :numen:forge:build releaseJars
```

遵守仓库 `AGENTS.md` 和 `CONTRIBUTING.md` 的测试流程。语言变动需要跑数据生成。最终全量 GameTest 结果与发布清单应一起检查；离线单测通过不等于双客户端联机验收。

两条构建命令分开运行。发给朋友的生产包位于 `minecraft-numen\build\release\forge\numen-forge-1.20.1-0.1.5-all.jar`，不要把开发环境未混淆的 JAR 当成发布包。此 1.20.1 分支的测试平台是 Forge 和 Fabric。

## 构建语音工具

在 `D:\Work\Program\MC` 运行：

```powershell
Numen-voice/.venv/Scripts/python.exe Numen-voice/numen_voice/build.py --prepare
Numen-voice/.venv/Scripts/python.exe Numen-voice/numen_voice/selftest.py
Numen-voice/.venv/Scripts/python.exe Numen-voice/numen_voice/build.py
Numen-voice/.venv/Scripts/python.exe Numen-voice/numen_voice/build.py --pack
```

发布工具使用白名单，只复制程序、模型、许可证及说明，不复制 Key、DPAPI 凭据、个人配置、日志或存档。输出在 `Numen-voice\releases`。Numen 模组对应的修改源码应随分发提供（LGPL-3.0），不要分发不带源码来源的私有补丁包。

## 网络路径

| 功能 | 发生位置 | 地址 |
| --- | --- | --- |
| 聊天模型 | 房主/服务端的原有 Numen 大脑 | 房主配置的模型接口 |
| 朋友的 V 转写 | 朋友本机 SenseVoice | `http://127.0.0.1:8890/v1/audio/transcriptions` |
| 朋友朗读 | 朋友本机 Edge TTS 桥接 | `http://127.0.0.1:8890/v1/audio/speech` |
| 语音服务状态 | 每台电脑自己 | `http://127.0.0.1:8890/health` |

本地音频服务端口不开放到局域网。朋友的 127.0.0.1 指朋友自己，不是房主。


## 共享交流验证与打包

在 `minecraft-numen` 下依照贡献指南先运行 `datagenAll`，再执行单元测试、共享 GameTest 四份并行副本、Forge/Fabric 默认全量 GameTest。不要用重启重试掩盖不稳定，也不要用仅开发环境可用的 JAR 发布。

```powershell
# 以下 Gradle 调用逐条执行，使用 Java 17
./gradlew.bat --no-daemon datagenAll
./gradlew.bat --no-daemon :agent:test :ai:test :script:test :numen-api:common:test :numen:common:test
./gradlew.bat --no-daemon :numen:forge:runGameTestServer -Pgametest=numen '-PgametestOnly=numen.sharedcompaniongametests.*' -PgametestCopies=4
./gradlew.bat --no-daemon --parallel :numen:forge:runGameTestServer :numen:fabric:runGameTestServer
./gradlew.bat --no-daemon releaseJars
python tools/verify_release.py
python tools/shared_verification_report.py
```

报告从当前 JUnit XML 和 `build/shared-verification` 中的日志快照读取结果；不要把旧日志冒充当前源码结果。`probe_shared_chat.py` 可用 `--config` 指定已有服务器库、`--profile` 指定单个 OpenAI 兼容档案、`--out` 指定结果文件，进行六个真实语义样例测试，会消耗模型调用额度。它不打印或复制 Key，不修改游戏配置；这不是两位真实玩家的完整联机测试。

版本化打包脚本为 `minecraft-numen/tools/package_numen_lan.py`；原 `Numen-voice/tools/package_numen_lan.py` 是兼容入口。生成报告后，先把 `minecraft-numen/docs/shared-verification.html` 和 `shared-verification-results.json` 复制到 `Numen-voice/docs`，再用语音工具的 `build.py --pack` 更新文档和独立 ZIP，再运行联机打包脚本，最后执行 `python tools/verify_release.py --packages` 校验生产 JAR、ZIP 每项 SHA256、源码与发布清单。

## 有界整理的模型探针

`./gradlew.bat --no-daemon :agent:compactionProbe` 使用实际的整理与 HTTP 代码，默认生成合成任务历史。需要显式设置环境变量 `NUMEN_MEMORY_OUT`（全新、位于忽略的 build 目录）、`NUMEN_BENCH_PROVIDER`、`NUMEN_BENCH_BASE_URL`、`NUMEN_BENCH_MODEL`、`NUMEN_BENCH_API_KEY`。`NUMEN_MEMORY_COMPAT` 可传模型档案中相同的兼容声明 JSON。不要把 Key 放进命令记录、源码或报告。

只有明确获得历史所有者对目的接口的授权后，才设置 `NUMEN_MEMORY_LOG` 为真实 `chat.jsonl`；探针复制日志后整理副本，不写源存档。`result.json` 只记录预算、结束原因、用量、耗时和体量；`private-context.jsonl` 与 `private-summary.txt` 包含原文，留在本地，不打包或提交 Git。每种策略一次调用，保留失败；不要重试到成功后只记录成功。

本次对比了继承自动思考、厂家顶层开关、自托管模板开关，以及旧段提示修正。实际 BUPT 接口采用模板写法；没有将同样开关自动发给所有未知模型。成功缩短不等于语义完全正确，需检查目标/约束保留、近期原文、模型推断是否越过旧段范围。默认 GameTest 使用脚本模型，不把它当作真实模型任务性能测试。
