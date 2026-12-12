<div align="center">

<img src="assets/branding/logo/svg/numen-square-transparent.svg" alt="Numen" width="128">

# Numen

[**English**](README_EN.md) · [简体中文](README.md)

![Minecraft](https://img.shields.io/badge/Minecraft-62B47A?style=flat-square)
![Java](https://img.shields.io/badge/Java-007396?style=flat-square&logo=openjdk&logoColor=white)
![License](https://img.shields.io/badge/code-LGPL--3.0-A8731E?style=flat-square)
![QQ](https://img.shields.io/badge/QQ%20Group-1121662678-12B7F5?style=flat-square&logo=qq&logoColor=white)
[![Discord](https://img.shields.io/badge/Discord-Join-5865F2?style=flat-square&logo=discord&logoColor=white)](https://discord.gg/FpDCV327vX)

[**Website**](https://numen.dwinovo.cn) · [**Installation**](#installation) · [**Getting Started**](#getting-started) · [**Architecture**](#architecture) · [**Plugins**](#plugins) · [**FAQ**](#faq)

<img src="assets/branding/numen-hero-2560.webp" alt="Numen" width="100%">

</div>

Numen is **a personal agent in Minecraft**. It runs in the game as a mod, explores the world, **makes its own decisions and acts to complete tasks**.

> [!TIP]
> Discussion takes place on [Discord](https://discord.gg/FpDCV327vX) and in QQ group **1121662678**. More information is available on the [website](https://numen.dwinovo.cn).

## Installation

Numen is published on [CurseForge](https://www.curseforge.com/projects/1581109) and [GitHub Releases](https://github.com/Dwinovo/minecraft-numen/releases), and can also be found by searching for **"Numen"** in a Minecraft launcher. The supported Minecraft versions and loaders are listed on the download pages.

## Getting Started

1. **Configure a model.** In game, press the key that opens the panel (it can be viewed or changed in the game's controls settings). On the settings page, choose a model provider and enter **your own API key**.
2. **Summon an agent.** Summon an agent from the panel and give it a name.
3. **Give instructions.** Describe the task in natural language.

Numen supports the **OpenAI** and **Anthropic** API protocols and includes presets for a number of model providers. Any other provider compatible with one of these protocols can be used by entering its address.

### External Brain

Numen can also act as an **MCP server** and be driven by an external agent, such as Claude Code, Codex, Cursor or any other client that supports MCP. Reasoning and token usage are then billed to that client, so its **subscription plan** can be used instead of pay-per-use API calls.

## Architecture

<p align="center">
  <img src="assets/diagrams/numen-architecture.svg" alt="Numen's layered architecture" width="760">
</p>

Numen is organized into **three layers**. The bottom layer is **Minecraft**, where the agent controls a real player. The middle layer is the interface exposed to the language model, built around a **Lua API** of **atomic actions** for perception, movement, digging, building and interaction; other mods can extend it through plugins. The top layer is the **language model**, which writes Lua programs that run in a sandbox and combine atomic actions, **completing many steps in a single call**.

The architecture is described in more detail on the [website](https://numen.dwinovo.cn).

## Plugins

**Any developer can register new Lua APIs with Numen through a plugin**, allowing the agent to use other mods. The `plugins` directory of this repository contains plugins for mods such as [Yes Steve Model](https://github.com/YesSteveModel/YesSteveModel) and [Touhou Little Maid](https://github.com/TartaricAcid/TouhouLittleMaid): through them, the model can change its own appearance with Yes Steve Model and tame maids with Touhou Little Maid. These plugins also serve as reference templates. The developer documentation is available on the [website](https://numen.dwinovo.cn).

## FAQ

**Does it work on multiplayer servers?**
**Yes.** Numen is required on both the server and every client. Each player uses their own API key and controls their own agents.

**Is it free?**
Numen is **open source and free**. Model calls use your own API key, and their cost depends on the provider you choose.

## Network and Privacy

- Numen sends data only to the services you configure: model providers, voice providers and MCP servers. API keys are stored on your computer and sent directly to the corresponding service, never through the game server or any other third party.
- The one exception is custom skins, which are signed through MineSkin (api.mineskin.org) so that other players can see them.
- Numen connects only to MCP servers configured in its settings or declared by installed Numen add-ons.
- Conversation history is stored with the world save.
- Numen collects no telemetry and does not check for updates.

## License

The source code is released under [LGPL-3.0](LICENSE); plugins that use the project through its API are not bound by it. Screenshots, the demo animation and diagrams are released under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), and all other art is reserved. See [licenses/ASSETS.txt](licenses/ASSETS.txt) for details.

## Acknowledgements

Thanks to every player who follows, downloads and uses Numen, and to every [contributor](https://github.com/Dwinovo/minecraft-numen/graphs/contributors) who reports issues or submits code. The open-source projects and research that Numen builds on are listed on the [website](https://numen.dwinovo.cn).
