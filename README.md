<div align="center">

<img src="assets/branding/logo/svg/numen-square-transparent.svg" alt="言出法随" width="128">

# 言出法随

[English](README_EN.md) · [**简体中文**](README.md)

![Minecraft](https://img.shields.io/badge/Minecraft-62B47A?style=flat-square)
![Java](https://img.shields.io/badge/Java-007396?style=flat-square&logo=openjdk&logoColor=white)
![License](https://img.shields.io/badge/code-LGPL--3.0-A8731E?style=flat-square)
![QQ](https://img.shields.io/badge/QQ%E7%BE%A4-1121662678-12B7F5?style=flat-square&logo=qq&logoColor=white)
[![Discord](https://img.shields.io/badge/Discord-%E5%8A%A0%E5%85%A5-5865F2?style=flat-square&logo=discord&logoColor=white)](https://discord.gg/FpDCV327vX)

[**官网**](https://numen.dwinovo.cn) · [**安装**](#安装) · [**快速开始**](#快速开始) · [**架构**](#架构) · [**插件**](#插件) · [**常见问题**](#常见问题)

<img src="assets/branding/numen-hero-2560.webp" alt="Numen 言出法随" width="100%">

</div>

言出法随是 **Minecraft 中的个人智能体**。它以模组的形式运行在游戏中，探索世界，**自主决策并采取行动完成任务**。

> [!TIP]
> 交流请加入 QQ 群 **1121662678** 或 [Discord](https://discord.gg/FpDCV327vX)。更多信息请见[官网](https://numen.dwinovo.cn)。

## 安装

言出法随发布于 [CurseForge](https://www.curseforge.com/projects/1581109) 与 [GitHub Releases](https://github.com/Dwinovo/minecraft-numen/releases)，也可在 Minecraft 启动器中搜索 **"Numen"** 下载。支持的 Minecraft 版本与加载器以下载页为准。

## 快速开始

1. **配置模型。** 进入游戏后按下打开面板的按键（可在游戏的按键设置中查看或修改），在设置页选择模型服务并填入**你自己的 API key**。
2. **召唤智能体。** 在面板中召唤一个智能体并为它命名。
3. **下达任务。** 用自然语言描述要完成的事。

言出法随支持 **OpenAI** 与 **Anthropic** 两种接口协议，并内置了部分模型服务的预设；兼容其中任一协议的其他服务，填入地址即可使用。

### 外接大脑

言出法随也可以作为 **MCP 服务器**，由外部智能体驱动，例如 Claude Code、Codex、Cursor 等任何支持 MCP 的客户端。此时推理与 token 消耗计入该客户端，可以使用其**订阅套餐**，而不必按量调用 API。

## 架构

<p align="center">
  <img src="assets/diagrams/numen-architecture.svg" alt="言出法随的分层架构" width="760">
</p>

言出法随的架构分为**三层**。最底层是 **Minecraft**，智能体在其中操纵一个真实的玩家。中间层是开放给大语言模型的接口，主体是由**原子动作**构成的 **Lua API**，涵盖感知、移动、挖掘、建造与交互，其他模组可经由插件扩展。最上层是**大语言模型**，它编写在沙箱中运行的 Lua 程序，组合原子动作，**一次调用即可完成多个步骤**。

架构的详细说明见[官网](https://numen.dwinovo.cn)。

## 插件

**任何开发者都可以通过插件向言出法随注册新的 Lua API**，使智能体能够使用其他模组。本仓库的 `plugins` 目录提供了[是，史蒂夫模型](https://github.com/YesSteveModel/YesSteveModel)、[车万女仆](https://github.com/TartaricAcid/TouhouLittleMaid)等模组的插件：借助它们，模型可以通过"是，史蒂夫模型"更换自己的外观，通过"车万女仆"驯服女仆。这些插件也可作为编写插件的参考模板，开发者文档见[官网](https://numen.dwinovo.cn)。

## 常见问题

**联机服能用吗？**
**能。** 服务端与每个客户端都需要安装言出法随。每位玩家使用自己的 API key，控制自己的智能体。

**需要付费吗？**
言出法随**开源免费**。模型调用使用你自己的 API key，费用取决于所选的模型服务。

## 网络与隐私

- 言出法随只向你配置的服务发送数据：模型服务、语音服务与 MCP 服务器。API key 保存在你的电脑上，直接发往对应服务，不经过游戏服务器或其他第三方。
- 唯一的例外是自定义皮肤：皮肤会经由 MineSkin（api.mineskin.org）签名，以便其他玩家看到。
- 言出法随仅连接设置中配置的、或已安装的言出法随扩展所声明的 MCP 服务器。
- 对话记录随存档保存。
- 言出法随不收集遥测数据，也不检查更新。

## 许可

本项目源代码以 [LGPL-3.0](LICENSE) 协议发布，通过 API 使用本项目的插件不受此限。截图、演示动图与架构图以 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) 协议发布，其余美术资源保留所有权利，详见 [licenses/ASSETS.txt](licenses/ASSETS.txt)。

## 致谢

感谢每一位关注、下载与使用言出法随的玩家，以及提交问题与代码的[贡献者](https://github.com/Dwinovo/minecraft-numen/graphs/contributors)。言出法随所借鉴的开源项目与研究工作见[官网](https://numen.dwinovo.cn)。
