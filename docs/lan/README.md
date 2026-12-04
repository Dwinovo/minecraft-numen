# Numen 联机安装与配置

本次模组源码基于 `Euler-lne/minecraft-numen` 的 `codex/shared-companions-1.20.1` 分支，Minecraft 1.20.1。Windows 语音工具无需安装 Python 或 Player2。

## 从这里开始

- **房主**：[HOST-GUIDE.md](HOST-GUIDE.md)，包含加载器选择、LLM 地址/Key/模型 ID、伙伴绑定、共享开关和局域网连接。
- **朋友**：[FRIEND-GUIDE.md](FRIEND-GUIDE.md)，包含每个语音字段怎么填、Forge/Fabric 的识别配置区别、R/Y/V 用法和排错。
- **构建开发**：[DEVELOPMENT.md](DEVELOPMENT.md)。

建议顺序：双方安装匹配 JAR → 房主配置并绑定 LLM → 房主开启共享并对局域网开放 → 朋友用 Y 验证文字回复 → 每台电脑读取实例配置、选择默认音色并保存全部音色 → 启动语音服务 → 用 V 验证。

## 先选加载器

| 实例 | 使用的模组 | 发布方式 |
| --- | --- | --- |
| Forge 1.20.1 | `numen-forge-1.20.1-0.1.5-all.jar` | `Numen-LAN-Windows.zip` 内含匹配的 Forge JAR、语音工具、文档及源码 |
| Fabric 1.20.1 | `numen-fabric-1.20.1-0.1.5.jar` | 使用对应 Fabric JAR，加独立 `Numen-Voice-Windows.zip`；Loader 至少 0.15.11 |

Forge 整合 ZIP 中的 JAR 不安装到 Fabric。房主和朋友使用相同加载器与匹配整合包，安装本次同一文件；0.1.5 版本号相同不保证网络格式相同。

## 哪些东西由谁配置

| 项目 | 房主 | 朋友 |
| --- | --- | --- |
| 聊天模型 Base URL、API Key、Model ID | 配置并绑定给 AI | 不需要，调用使用主人的接口 |
| 共享同伴 | 对指定 AI 开启 | R 选择，再用 Y/V 聊天 |
| 公开聊天 | 默认关闭，可逐只开启 | 开启时能看到双方新文字，不补历史 |
| 麦克风、语音识别、本机朗读 | 需要语音时在自己电脑配置 | 在自己电脑配置，不用房主 Key |

识别：V 录音 → 本机 SenseVoice → 转写文字 → 房主 AI。朗读：发给当前交流者的 AI 回复 → 交流者本机 Edge TTS → 从游戏中的 AI 位置播放。SenseVoice 离线运行，Edge TTS 需要联网。

**声音不是全服广播：**朋友不配置 LLM 也可以听到自己与共享 AI 交流时的回复。朋友旁观房主聊天时，公开聊天只让其看到文字，不自动播放声音。

## 分发与配置保存

完整解压发布 ZIP，保留 EXE 旁的 `_internal`。各自选择实际游戏实例目录，保存前退出游戏；按文档设置后先“试听”，再进游戏。

新版工具自动识别 Forge/Fabric 并写入各自的 STT 配置，同时导入全部 Edge TTS 音色（本次目录 315 个）到游戏声线列表。可选择默认音色并补全自有未绑定伙伴；已有绑定保留。需搭配本次支持“全部声线选择”的新 JAR，游戏里的显式声线优先。详细字段与手工核对方法见朋友说明。所有本机语音地址都指自己的电脑，不能填成房主 IP，也不能拿来当 LLM 接口。

请发送整理好的发布包，不发送整个 `Numen-voice` 工作目录。旧 `Minecraft-Friend-Voice-Windows.zip` / `MCFriendVoice.exe` 是 Player2 方案，现已移至 `legacy`，不用于本次 Numen。
