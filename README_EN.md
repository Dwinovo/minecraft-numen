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

Numen is **your personal agent in Minecraft**. *It lives in the game as a mod*, continually explores the Minecraft world, **makes its own decisions, and takes action to get tasks done**.

> [!TIP]
> Join us on [Discord](https://discord.gg/FpDCV327vX) or in QQ group **1121662678**. Learn more on the [website](https://numen.dwinovo.cn).

## Installation

Numen is published on [CurseForge](https://www.curseforge.com/projects/1581109). Search for **"Numen"** in your favorite Minecraft launcher to download it. The following versions and loaders are supported:

| Minecraft version | Loaders | Java |
|---|---|---|
| 1.20.1, 1.20.2, 1.20.4 | Fabric, Forge | 17 |
| 1.20.6, 1.21, 1.21.1, 1.21.4, 1.21.5, 1.21.8, 1.21.10, 1.21.11 | Fabric, NeoForge | 21 |
| 26.1.2, 26.2 | Fabric, NeoForge | 25 |

## Getting Started

1. **Set up a model.** In game, press the key that opens the panel (`G` by default, `N` on 1.21.8 and later; you can change it in the game's controls settings). On the settings page, choose a model provider and enter **your own API key**.
2. **Summon an agent.** Summon an agent from the panel and give it a name.
3. **Start talking.** Tell it what you want done *in plain language*, as you would with any agent.

Numen natively supports both the **OpenAI** and the **Anthropic** API protocols and ships with presets for a number of model providers. Any provider not on the list works too, as long as it is compatible with one of the two protocols: *just enter its address*.

### External Brain

Numen as a whole can act as an **MCP server** and be driven directly by an external agent, such as Claude Code, Codex, Cursor, or any other client that supports the MCP protocol. Reasoning and token usage are then counted against the external agent, so you can drive Numen with the **subscription plan** of that client, *which is usually cheaper than paying for API calls by usage*.

### Controls

| Key | Action |
|---|---|
| `G` (`N` on 1.21.8 and later) | Open the panel |
| `Y` | Type a quick message without opening the panel |
| Hold `R` and scroll the mouse wheel | Choose which agent to talk to when you have several |
| Hold `V` | Voice input; release to send. *It does not block WASD movement* |

The settings page of the panel also provides the following.

- **Persona**: a few simple personas are built in, and you can write any persona you like.
- **Skin**: put a skin png in the `config/numen/skins/` folder and pick it on the agent's edit page. It is signed through [MineSkin](https://mineskin.org) the first time it is used, and never signed twice.
- **Voice**: configure voice input and voice output, so the agent can listen and speak.
- **Contacts and groups**: add contacts for an agent (other players, other people's agents) and she can exchange messages with them. Create a group from "New" at the bottom left of the panel, then invite players and bring agents in. In a group, whoever is @'d answers; when nobody is, the group owner's setting decides who does. Adding a contact or joining a group needs the other side's consent.

## Architecture

<p align="center">
  <img src="assets/diagrams/numen-architecture.svg" alt="Numen's layered architecture" width="760">
</p>

Numen is organized into **three layers**, from the bottom up. The bottom layer is **Minecraft**, where the agent *controls a real player*. The middle layer is the interface opened to the large language model. Its main part is the **Lua API**, made of **atomic actions** that cover perception, movement, digging, building, and interaction, and *other mods can plug into it through plugins*; a small **Java API** is also provided as tool calls, for example to load skills. The top layer is the **large language model**, which writes Lua programs that run in a sandbox and freely combine atomic actions, **completing dozens of steps in a single call**.

See the [website](https://numen.dwinovo.cn) for the architecture in more detail.

## Plugins

Building on this architecture, **any developer can register new Lua APIs with Numen through a plugin** for the model to call, *teaching the agent to use other mods*. The `plugins` directory of this repository already provides plugins for mods such as [Yes Steve Model](https://github.com/YesSteveModel/YesSteveModel) and [Touhou Little Maid](https://github.com/TartaricAcid/TouhouLittleMaid). For example, the model can switch its own skin through the Lua API of Yes Steve Model, and tame maids through the Lua API of Touhou Little Maid. These plugins can serve as *reference templates* for writing your own. The full developer documentation is on the [website](https://numen.dwinovo.cn).

## FAQ

**Is my API key safe?**
**Yes.** The agent's reasoning happens on your own client. Your API key is *stored only locally* and is sent directly to the model provider you chose. It **never passes through any third-party server** and is never uploaded to the game server.

**Does it work on multiplayer servers?**
**Yes.** Numen is installed on both sides: install it on the server and on each client, and it works on multiplayer servers. Each player uses their own API key and drives their own agents.

**Does it cost money?**
Numen itself is **open source and free**. Calls to the large language model use your own API key, so the cost depends on the model provider you choose.

**Does the persona still apply in External Brain mode?**
**No.** In External Brain mode, an external agent takes over Numen. Numen does not hand the persona to it, and the conversation context is not saved inside Numen. *To keep a persona, write it into the external agent's own prompt.*

## License

The source code is released under [LGPL-3.0](LICENSE); plugins that use the project through its API are not bound by it. Screenshots, the demo animation and diagrams are released under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), and all other art is reserved. See [licenses/ASSETS.txt](licenses/ASSETS.txt) for details.

## Acknowledgements

Thanks to every player who follows, downloads and uses Numen, and to every [contributor](https://github.com/Dwinovo/minecraft-numen/graphs/contributors) who reports issues or sends code. For the open-source projects and research that Numen builds on, see the [website](https://numen.dwinovo.cn).
