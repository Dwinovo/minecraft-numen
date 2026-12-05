"""Render the stable-branch UI fix evidence without publishing private game logs."""
from pathlib import Path
import hashlib
import html
import io
import json
import re
import subprocess
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def main():
    units = []
    for module in ['agent', 'ai', 'script', 'numen-api/common', 'numen/common']:
        totals = dict(tests=0, failures=0, errors=0, skipped=0)
        for file in (ROOT / module / 'build/test-results/test').glob('TEST-*.xml'):
            suite = ET.parse(file).getroot()
            for key in totals:
                totals[key] += int(suite.get(key, '0'))
        units.append(dict(module=module, **totals))
    games = []
    for name in ['shared-ui-targeted.log', 'shared-ui-full-forge.log', 'shared-ui-full-fabric.log']:
        path = ROOT / 'build' / name
        if not path.exists():
            continue
        text = path.read_text(encoding='utf-8', errors='replace')
        passes = re.findall(r'All (\d+) required tests passed', text)
        failures = re.findall(r'\[numen-gametest-ticks\] failed[^\n]+', text)
        games.append(dict(name=name, passed=bool(passes) and not failures,
                          required=int(passes[-1]) if passes else None, failures=failures,
                          sha256=hashlib.sha256(path.read_bytes()).hexdigest()))
    artifacts = []
    for path in sorted((ROOT / 'build/release').glob('*/*.jar')):
        data = path.read_bytes()
        with zipfile.ZipFile(io.BytesIO(data)) as mod:
            features = json.loads(mod.read('numen_lan_features.json'))
            assert features['sharedGuestNameRendering'] is True
            api_name = next(n for n in mod.namelist() if n.endswith('.jar') and 'numen_api-' in n)
            with zipfile.ZipFile(io.BytesIO(mod.read(api_name))) as api:
                bytecode = api.read('com/dwinovo/numen/api/client/screen/chat/ChatView.class')
                assert b'bubbleNameColor' in bytecode
            assert mod.testzip() is None
        artifacts.append(dict(name=path.name, loader=path.parent.name, bytes=len(data),
                              sha256=hashlib.sha256(data).hexdigest()))
    result = dict(source=subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=ROOT, text=True).strip(),
                  branch='codex/shared-companions-1.20.1', installedObservedSha256='921fc5502af9cca709e4f2ed684bb49b9275835a730990bcb2c3b250fe1b4353', units=units, games=games, artifacts=artifacts,
                  graphicalAcceptance='pending: no two-client graphical retest of the repaired JAR yet',
                  layoutChecks=json.loads((ROOT / 'build/layout-checks.json').read_text())
                      if (ROOT / 'build/layout-checks.json').exists() else [],
                  compaction=dict(status='diagnosed, not modified by UI fix', threshold=47616,
                                  before=58280, afterNextRequest=54402, durationMs=288462,
                                  summaryChars=[3629, 10973, 14358, 17916, 25445, 28498]))
    out = ROOT / 'docs'
    (out / 'shared-ui-verification-results.json').write_text(
        json.dumps(result, ensure_ascii=False, indent=2), encoding='utf-8', newline='\n')
    esc = html.escape
    test_rows = ''.join(f'<tr><td>{esc(r["module"])}</td><td>{r["tests"]}</td>'
                        f'<td>{r["failures"] + r["errors"]}</td><td>{r["skipped"]}</td></tr>' for r in units)
    game_rows = ''.join(f'<tr><td>{esc(r["name"])}</td><td>{r["required"]}</td>'
                        f'<td>{"通过" if r["passed"] else "未通过"}</td></tr>' for r in games)
    jar_rows = ''.join(f'<tr><td>{esc(r["loader"])}</td><td>{r["bytes"]:,}</td>'
                       f'<td><code>{r["sha256"]}</code></td></tr>' for r in artifacts)
    bars = ''.join(f'<div class="bar"><span>第 {i+1} 次 · {n:,} 字符</span>'
                   f'<i style="width:{n/28498*100:.1f}%"></i></div>'
                   for i, n in enumerate(result['compaction']['summaryChars']))
    document = f'''<!doctype html><html lang="zh-CN"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1"><title>Numen · 稳定版界面回归</title>
<style>*{{box-sizing:border-box}}body{{margin:0;color:#183044;background:#eef3f8;font:16px/1.8 system-ui,"Microsoft YaHei",sans-serif}}main{{max-width:1100px;margin:auto;padding:40px 20px}}header{{background:#102d43;color:white;padding:36px;border-radius:24px}}h1{{font-size:32px;line-height:1.3}}h2{{font-size:22px}}section{{background:white;border:1px solid #d8e4ee;border-radius:22px;padding:28px;margin:22px 0}}small,.muted{{color:#64798a}}header small{{color:#abcfdf}}.tag{{color:#13684f;background:#e4f5ed;border-radius:8px;padding:4px 10px}}.notice{{border-left:4px solid #e4a73e;background:#fff8e8;padding:14px}}.scroll{{overflow-x:auto}}table{{border-collapse:collapse;width:100%}}th,td{{padding:12px;border-bottom:1px solid #dfE8ee;text-align:left}}th{{background:#f4f8fb}}code{{font-size:12px;overflow-wrap:anywhere}}.bar{{margin:14px 0}}.bar span{{font-size:14px}}.bar i{{display:block;height:12px;background:linear-gradient(90deg,#3985bd,#54b7b0);border-radius:5px}}a{{color:#1764a1}}@media(max-width:600px){{header,section{{padding:20px}}h1{{font-size:26px}}}}</style>
<main><header><small>NUMEN / STABLE BRANCH / ISSUE EVIDENCE</small><h1>滚到底部闪屏：定位、修复与验证</h1><p>原共享分支修复 · 不含 BT 调度器变更</p></header>
<section><h2>01 / 为什么只有底部出问题</h2><p>共享提问在聊天历史尾部绘制。访客气泡有姓名、没有 AI 头像 UUID；姓名取色却调用了空 UUID 的 hashCode，日志中的栈为 ChatView.nameColor → bubbleFrame → renderBlocks。不可见的消息不绘制，所以滚到尾部才触发。</p><p>异常跨过了 disableScissor，裁剪状态留给后续帧，导致黑边、画面缩在矩形里和闪动。Y 能暂时恢复画面，旧 G 再次绘制相同消息就会复现。</p><p><span class="tag">代码已修复</span> 玩家姓名按玩家气泡取色；AI 回复继续按 AI 身份取色。裁剪、透明度和入场动画矩阵通过 finally 成对释放；异常仍向上报告，不吞掉。</p></section>
<section><h2>02 / 软件测试分别证明什么</h2><p>新增测试覆盖：日夜主题下有姓名但无 AI UUID 的访客气泡；AI 名字颜色保持一致；向共享卡片绘制注入异常后，确认只弹出本层裁剪、父级裁剪保留、透明度复原，并且原异常继续传播。</p><div class="scroll"><table><tr><th>单元模块</th><th>用例</th><th>失败/错误</th><th>跳过</th></tr>{test_rows}</table></div><div class="scroll"><table><tr><th>游戏回归</th><th>必需用例</th><th>结果</th></tr>{game_rows}</table></div><p class="notice">这些是无头软件测试。尚未用修复版完成房主与访客两个图形客户端的 G 底部滚动验收；不把无头服务器回归写成已实机验证闪屏消失。首次定向命令误把 batch 名当作 suite 名，只启动了 1 个握手用例；该日志保留为 shared-ui-targeted-invalid-selection.log，不计入共享场景验证。后续使用 numen 套件与 SharedCompanionGameTests 类名过滤。</p></section>
<section><h2>03 / 记忆为什么反复整理</h2><p>12:06:20 开始 → 12:11:09 完成，耗时 288,462 ms。摘要增长如下；不是定时器频繁，而是累积摘要没有充分收缩。</p>{bars}<p>窗口 64,000 − 预留 16,384 = 触发线 47,616 token。整理后下一轮请求仍有 54,402 token，于 12:12:31 再次触发。输出摘要没有独立预算，更新提示又要求保留旧信息，存在持续膨胀的机制。界面进度是字数估计，97% 不表示即将完成。</p><p class="notice">本次只修复界面并明确显示 COMPACT 状态；摘要策略尚未更改。后续应验证有预算的当前状态摘要、过期信息淘汰和恢复任务所需信息保留，不能仅调低触发频率或截断原文。</p></section>
<section><h2>04 / 访客、队列、拾取和技能记忆</h2><p>日志中访客“你好”已收到；两条持久请求最终是已取消，未见权限拒绝。修复后检查请求卡，已取消消息需要重发。排队数只计算待处理的共享消息，不等于身体任务步骤数。</p><p>此次挖矿代码先连续 dig，后来才 collect。dig 本身不拾取；mine 封装挖掘后拾取，collect 逐个走向掉落物。不可达物品跳过并报告，已有寻路与危险本能仍在；它不是逐件风险收益评估，附近尚未追击的怪物也不保证触发逃跑。</p><p>聊天摘要、札记、长期目标和显式保存的 Lua 模块已存在；模块还有运行成功记录。尚无“成功代码自动验证并晋升技能”的流水线。技能目录、消息收件箱、身体任务队列分别管理能力、事件和动作，不能视为同一个优先队列。</p></section>
<section><h2>05 / 修复包与使用</h2><div class="scroll"><table><tr><th>加载器</th><th>字节</th><th>SHA-256</th></tr>{jar_rows}</table></div><p>房主和朋友完全退出游戏后，一起替换各自加载器对应的同一份 JAR；不能同时留下旧 Numen。无需重新生成语音工具，不要把 Forge 包装入 Fabric。修复包与现有公开聊天、行动审批规则一致。</p><p>受测代码提交：<code>{esc(result['source'])}</code><br><a href="shared-ui-verification-results.json">结构化结果</a> · <a href="lan/HOST-GUIDE.md">房主说明</a> · <a href="shared-verification.html">先前共享功能测试</a></p></section></main></html>'''
    (out / 'shared-ui-verification.html').write_text(document, encoding='utf-8', newline='\n')
    print(json.dumps(dict(units=sum(r['tests'] for r in units), games=games, artifacts=len(artifacts))))


if __name__ == '__main__':
    main()
