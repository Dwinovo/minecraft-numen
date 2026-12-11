# 0037 接进来的 MCP 服务器只走 Streamable HTTP:去掉 stdio,Numen 里没有启动外部进程的代码

- 状态:已接受,已落地
- 日期:2026-12-11
- 修订:[0019](0019-own-mcp-implementation.md)(决定 3 客户端的 stdio 子进程、决定 4 的 `StdioClientTransport` 与 Windows 的 `cmd /c`)
- 另见:`mcp/src/main/java/com/dwinovo/numen/mcp/client/ClientTransport.java` 头注里的 TODO;`docs/input-pipeline.md` §五

## 背景

MCP 规范有两种传输:stdio(客户端把服务器当子进程起,经标准输入输出收发)与 Streamable HTTP。0019 两种都做了:玩家在设置里填一条命令
(如 `cmd /c npx -y <服务器>`),Numen 在主人的电脑上把它起起来。

0.1.5 与 0.1.6.1 上传 CurseForge 后都"处理失败"(failed processing … obfuscated code or corrupt files),转进人工审核。逐个拆包上传定位到的
原因:**平台的自动处理把任何启动外部进程(`ProcessBuilder.start`)的类判为处理失败**。只含一个这样的类、十来行代码的包也一样;与写法、类名、
在哪个方法里起、编译器都无关。0.1.4.1 的旧 stdio 类能过,是因为它的字节此前审过、按哈希放行,改动一个字节就同样转人工。第三方库、数据文件、
OAuth、其余所有类都不触发。

"模组按配置在玩家电脑上启动任意程序"在平台看来就是恶意模组的行为,这条检查本身是合理的。换一种写法绕开检查是绕过平台的安全审核,不做;
分平台出两套构建(CurseForge 一套没有 stdio、别处一套有)是两种行为、两份打包,也不做。

## 决定

1. **客户端只有 Streamable HTTP 一种传输**:删除 `StdioClientTransport`。`ClientTransport` 仍是窄接口,现在只有 `HttpClientTransport` 一个实现;
   只为子进程存在的"整条连接断了"回调(`Inbound.closed`)随之删除。
2. **条目只描述 HTTP 服务器**:`McpServerSpec` 去掉 `type`、`command`、`args`、`env`;`url` 必填,没有地址的条目读不通(`IllegalArgumentException`),
   和别的写错的条目一样记一笔日志、跳过。连接、状态、界面里按类型分支的地方全部删除:设置表单没有类型切换,只有地址、请求头、密钥用的服务名;
   列表状态不再标类型。
3. **Numen 里没有启动外部进程的代码**:不以别的 API(`Runtime.exec` 等)替代。要接只有 stdio 的服务器,由玩家在游戏外自己用网关
   (`supergateway`、`mcp-proxy` 一类)把它包成 HTTP 地址再填进来;进程是玩家自己起的,不归模组管。
4. **将来要加回 stdio**:先和平台把这条路说通,再写成 `ClientTransport` 的第二个实现,条目加回命令、参数、环境变量,`McpLink` 按条目选传输,
   并加回"连接断了让还在等的请求全部失败"的回调。要点写在 `ClientTransport` 头注的 TODO 里,只此一处。

## 后果

- 发行 jar 里不再有启动进程的类,CurseForge 的自动处理不再因此转人工。
- 玩家不能在游戏里直接填 `npx …` 这类本地 MCP 服务器;已经存下的 stdio 条目读不通:不再连接,设置的列表里不显示,日志里写明缺地址。
- 规范对客户端是"应当尽量支持 stdio"(SHOULD),不是必须;一致性测试的客户端场景走 HTTP,不受影响。验客户端的 everything 服务器改以
  `streamableHttp` 方式起。
- 端点那一侧(外部的 AI 程序连 Numen)不变:Numen 只开 HTTP 端点,只支持 stdio 的程序照旧经 `mcp-remote` 接进来,进程由对方起。
