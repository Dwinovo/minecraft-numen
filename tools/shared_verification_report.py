"""Build an offline HTML report from test receipts, not hand-written pass counts."""
from pathlib import Path
import datetime
import hashlib
import html
import json
import re
import subprocess
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
EVIDENCE = ROOT / 'build/shared-verification'


def read(name, default):
    p = EVIDENCE / name
    return json.loads(p.read_text(encoding='utf-8')) if p.exists() else default


def sha(p):
    return hashlib.sha256(p.read_bytes()).hexdigest()


def main():
    units = []
    interesting = []
    for module in ['agent', 'ai', 'script', 'numen-api/common', 'numen/common']:
        totals = dict(tests=0, failures=0, errors=0, skipped=0)
        files = sorted((ROOT / module / 'build/test-results/test').glob('TEST-*.xml'))
        for p in files:
            suite = ET.parse(p).getroot()
            for key in totals:
                totals[key] += int(suite.get(key, 0))
            if any(s in suite.get('name', '') for s in ['SharedChat', 'SharedViews', 'SharedWire', 'MessageScheduling', 'MessagePolicy']):
                for t in suite.findall('testcase'):
                    interesting.append({'suite': suite.get('name').rsplit('.', 1)[-1], 'name': t.get('name'),
                                        'passed': t.find('failure') is None and t.find('error') is None and t.find('skipped') is None})
        units.append({'module': module, **totals, 'xml_files': len(files)})
    game = []
    for filename in ['forge-shared-copies4.log', 'forge-full.log', 'fabric-full.log']:
        p = EVIDENCE / filename
        if not p.exists():
            continue
        log = p.read_text(encoding='utf-8', errors='replace')
        counts = re.findall(r'All (\d+) required tests passed', log)
        failed = re.findall(r'\[numen-gametest-ticks\] failed [^\n]+', log)
        cases = re.findall(r'\[numen-gametest-ticks\] passed (-?\d+)/(\d+) (\d+)ms ([^\s]+)', log)
        game.append({'run': filename, 'passed': bool(counts) and not failed, 'required': int(counts[-1]) if counts else None,
                     'failed_cases': failed, 'sha256': sha(p), 'cases': [{'name': c[3], 'ticks': int(c[0]), 'limit': int(c[1])} for c in cases]})
    listed = subprocess.check_output(['git', 'ls-files', '-z', '--cached', '--others', '--exclude-standard'], cwd=ROOT).decode().split('\0')
    digest = hashlib.sha256()
    for name in sorted(set(listed)):
        p = ROOT / name
        if p.is_file() and p.suffix in ['.java', '.gradle', '.properties', '.json'] and not name.startswith('docs/'):
            digest.update(name.encode() + b'\0' + p.read_bytes() + b'\0')
    result = {'generated_at': datetime.datetime.now().astimezone().isoformat(),
              'branch': subprocess.check_output(['git', 'branch', '--show-current'], cwd=ROOT, text=True).strip(),
              'base_commit': subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=ROOT, text=True).strip(),
              'code_fingerprint_sha256': digest.hexdigest(), 'protocol': 10,
              'units': units, 'focused_cases': interesting, 'gametests': game,
              'live_model': read('live-model.json', {}), 'investigations': read('investigations.json', []),
              'steps': read('steps.json', {}), 'artifacts': read('artifacts.json', []), 'candidates': read('candidates.json', []),
              'earlier_runs': [], 'environment': {'minecraft':'1.20.1','java':'17','forge_test_target':'47.4.10','fabric_loader':'0.15.11'},
              'two_real_clients': 'not_run', 'rendered_minecraft_ui': 'not_run'}
    for filename in ['forge-shared-copies4-initial.log','forge-full-before-lifecycle-fix.log','fabric-full-before-lifecycle-fix.log','forge-shared-copies4-lifecycle.log','forge-full-before-semantic-review.log','fabric-full-before-semantic-review.log']:
        path = EVIDENCE / filename
        if path.exists():
            log = path.read_text(encoding='utf-8',errors='replace')
            found = re.findall(r'All (\d+) required tests passed',log)
            result['earlier_runs'].append({'run':filename,'required':int(found[-1]) if found else None,
                'passed':bool(found) and '[numen-gametest-ticks] failed ' not in log,'sha256':sha(path),'scope':'intermediate source, not final artifact'})
    out = ROOT / 'docs/shared-verification-results.json'
    out.write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding='utf-8')
    esc = lambda x: html.escape(str(x))
    pill = lambda passed: '<span class="pill '+('ok' if passed else 'warn')+'">'+('通过' if passed else '未通过 / 未完成')+'</span>'
    unit_rows = ''.join('<tr><td>'+esc(u['module'])+'</td>'+''.join('<td>'+str(u[k])+'</td>' for k in ['tests','failures','errors','skipped'])+'</tr>' for u in units)
    game_rows = ''.join('<tr><td>'+esc(g['run'])+'</td><td>'+str(g['required'])+'</td><td>'+pill(g['passed'])+'</td><td><code>'+g['sha256'][:16]+'…</code></td></tr>' for g in game)
    earlier_rows = ''.join('<tr><td>'+esc(g['run'])+'</td><td>'+str(g['required'])+'</td><td>'+pill(g['passed'])+'</td></tr>' for g in result['earlier_runs'])
    live = result['live_model'].get('cases', [])
    live_rows = ''.join('<tr><td>'+esc(c['message'])+'</td><td>'+('行动需批准' if c['expected_action'] else '普通交流')+'</td><td>'+esc(c.get('action') or '无行动提案')+'</td><td>'+str(c['seconds'])+' s</td><td>'+pill(c['passed'])+'</td></tr>' for c in live)
    case_rows = ''.join('<tr class="case"><td>'+esc(c['suite'])+'</td><td>'+esc(c['name'])+'</td><td>'+pill(c['passed'])+'</td></tr>' for c in interesting)
    artifact_rows = ''.join('<tr><td>'+esc(a['name'])+'</td><td>'+str(a['bytes'])+'</td><td><code>'+esc(a['sha256'])+'</code></td><td>'+pill(a['passed'])+'</td></tr>' for a in result['artifacts'])
    candidates = ''.join('<tr><td>'+esc(c['name'])+'</td><td><code>'+esc(c['source_commit'])+'</code></td><td>'+('采用' if c['selected'] else '未采用')+'</td><td>'+esc(c['reason'])+'</td></tr>' for c in result['candidates'])
    investigation = ''.join('<article class="incident"><b>'+esc(i['stage'])+' · '+esc(i['result'])+'</b><p>'+esc(i.get('cause_zh',i['cause']))+'</p><p>修正：'+esc(i.get('fix_zh',i['fix']))+'</p></article>' for i in result['investigations'])
    steps = ''.join('<li>'+esc(k)+' '+pill(v.get('passed',False))+'</li>' for k,v in result['steps'].items())
    total = sum(u['tests'] for u in units)
    passed_game = sum(g['required'] or 0 for g in game if g['passed'])
    content = '''<!doctype html><html lang="zh-CN"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Numen · 共享交流验证报告</title><style>
:root{--ink:#152c43;--muted:#61758a;--line:#dce5ed;--blue:#2563eb;--green:#077a60}*{box-sizing:border-box}body{margin:0;background:#f2f6fa;color:var(--ink);font:15px/1.75 "Segoe UI","Microsoft YaHei",sans-serif}header{background:linear-gradient(120deg,#102a43,#174f73);color:white;padding:58px max(6vw,24px) 40px}header small{letter-spacing:3px;color:#8ee4d1;font-weight:700}h1{font-size:40px;line-height:1.3;margin:14px 0}header p{max-width:850px;color:#d4e4ef}main{max-width:1240px;margin:auto;padding:30px 24px 64px}nav{display:flex;gap:18px;flex-wrap:wrap;margin-bottom:24px}a{color:#2563eb;text-decoration:none}nav a{border-bottom:2px solid #9bc7ea;padding:4px}section{background:white;border:1px solid var(--line);border-radius:18px;padding:28px;margin:22px 0;box-shadow:0 8px 24px #132b4310}h2{font-size:23px;margin:0 0 14px}h3{font-size:17px;margin:22px 0 10px}p{margin:9px 0}.muted,small{color:var(--muted)}.stats{display:grid;grid-template-columns:repeat(4,1fr);gap:16px}.stat{background:white;border:1px solid var(--line);border-radius:16px;padding:22px}.stat strong{display:block;font-size:33px;line-height:1.4}.stat span{font-size:13px;color:var(--muted)}table{border-collapse:collapse;width:100%;font-size:14px}th{text-align:left;background:#f1f6fb;color:#526b83;font-size:12px}th,td{padding:13px 12px;border-bottom:1px solid var(--line);vertical-align:top}td code{font-size:11px;overflow-wrap:anywhere}code{font-family:Consolas,monospace}.scroll{overflow-x:auto}.pill{display:inline-block;white-space:nowrap;padding:2px 9px;border-radius:20px;font-size:12px;font-weight:600}.ok{background:#e2f7ee;color:#067457}.warn{background:#fff0d4;color:#975c05}.callout{border-left:4px solid #3792d0;padding:12px 18px;background:#edf6fc;border-radius:0 8px 8px 0}.flow{display:grid;grid-template-columns:repeat(4,1fr);gap:12px;margin:20px 0}.flow div{padding:16px;background:#f0f6fb;border-radius:12px;border-top:3px solid #3a94b8}.flow b{display:block}.selected{background:#eaf7f2}.incident{border:1px solid #f0d59c;background:#fffbf1;padding:16px;border-radius:10px;margin:14px 0}details{border-top:1px solid var(--line);margin-top:20px;padding-top:12px}summary{cursor:pointer;font-weight:600}input{padding:10px 14px;width:100%;border:1px solid var(--line);border-radius:9px;margin:14px 0}footer{font-size:12px;color:var(--muted);overflow-wrap:anywhere}li{margin:8px 0}@media(max-width:760px){.stats,.flow{grid-template-columns:repeat(2,1fr)}h1{font-size:29px}section{padding:18px}header{padding:35px 24px}}@media print{body{background:white}section{box-shadow:none;break-inside:avoid}nav,input{display:none}header{padding:24px;color:#152c43;background:none}header p{color:#526b83}}
</style><header><small>NUMEN / ENGINEERING VALIDATION</small><h1>让聊天可见，让行动有序</h1><p>在 Numen 原有循环上增加共享历史、消息队列与主人审批。短聊使用无工具的可取消咨询，任务需要模型时优先让位；不把长程序等同于无需监督。</p><p>分支 <code>@@BRANCH@@</code> · 协议 10 · @@DATE@@</p></header><main>
<nav><a href="#decision">方案选择</a><a href="#papers">论文依据</a><a href="#tests">验证结果</a><a href="#live">真实模型</a><a href="#issues">失败记录</a><a href="#release">发布核对</a></nav>
<div class="stats"><div class="stat"><strong>@@UNIT@@</strong><span>单元测试用例（各模块 XML）</span></div><div class="stat"><strong>@@GAME@@</strong><span>已通过的服务器测试实例</span></div><div class="stat"><strong>@@LIVE@@</strong><span>真实模型语义样例通过数</span></div><div class="stat"><strong>1</strong><span>原有行动执行循环</span></div></div>
<section id="decision"><h2>01 / 为什么选择这个实现</h2><p>旧入口把访客消息排在整个行动回合之后，长程序会阻挡回复。新的咨询共用现有模型端口和计费路径，不进入行动历史，不拥有世界工具。</p><div class="flow"><div><b>接收并记录</b>请求编号、身份、队列状态</div><div><b>LLM 理解与回复</b>人设 + 本人历史 + 任务快照</div><div><b>行动等待主人</b>批准 / 拒绝由连接身份校验</div><div><b>原有循环执行</b>等待任务收场，继续过权限层</div></div><div class="scroll"><table><tr><th>比较方法</th><th>长任务聊天</th><th>监督与行动一致性</th><th>结论</th></tr><tr><td>等待整个 run 结束（旧入口）</td><td>被长程序阻挡</td><td>单执行者</td><td>对照基线；代码检查确认等待条件</td></tr><tr><td>两个有工具的模型无条件并发</td><td>可同时生成</td><td>可能竞争身体和目标</td><td>设计阶段排除，未作为产品试跑</td></tr><tr class="selected"><td>同端口、无工具、可取消咨询</td><td>实际空档时可回复</td><td>监督抢先，行动审批，单执行者</td><td>采用；由状态、竞态及服务器测试验证</td></tr></table></div><p class="muted">“更好”指已验证的行为改进，不代表对所有模型、硬件和网络均有延迟优势；没有伪造多算法性能跑分。</p><h3>实际构建的候选包</h3><table><tr><th>候选</th><th>源码</th><th>选择</th><th>依据</th></tr>@@CANDIDATES@@</table></section>
<section id="papers"><h2>02 / 论文依据与边界</h2><table><tr><th>原始论文</th><th>支撑的原则</th><th>不声称证明</th></tr><tr><td><a href="https://arxiv.org/abs/2210.03629">ReAct · ICLR 2023</a></td><td>推理、行动与观察相互衔接；保留 Numen 原执行循环。</td><td>多人消息队列或该模组实现的正确性</td></tr><tr><td><a href="https://proceedings.mlr.press/v205/huang23c.html">Inner Monologue · PMLR 2023</a></td><td>具身任务持续利用环境和成功检测反馈；不能牺牲监督换聊天。</td><td>本次抢占策略的最优时延</td></tr><tr><td><a href="https://arxiv.org/abs/2309.02427">CoALA · TMLR 2024</a></td><td>区分记忆、决策、外部行动；咨询和行动的权限不同。</td><td>提示词分类永不出错</td></tr></table><p class="callout">论文是架构依据。本项目的取消竞态、审批、同步与构建正确性，必须另由软件测试证明。</p></section>
<section id="tests"><h2>03 / 多层验证</h2><p>单元测试检查状态和错误分支；GameTest 在真实 Minecraft 服务器中使用脚本模型，检查任务、网络、身份和生命周期。四份并行副本在一次服务器启动内运行，不通过反复重启碰运气。</p><div class="scroll"><table><tr><th>模块</th><th>用例</th><th>失败</th><th>错误</th><th>跳过</th></tr>@@UNIT_ROWS@@</table></div><h3>服务器回归</h3><div class="scroll"><table><tr><th>日志快照</th><th>必需项</th><th>结果</th><th>日志指纹</th></tr>@@GAME_ROWS@@</table></div><details><summary>展开阶段性回归记录（中间源码，不冒充最终包）</summary><table><tr><th>阶段</th><th>必需项</th><th>结果</th></tr>@@EARLIER_ROWS@@</table></details><p>覆盖：长程序与短聊并存、程序反馈抢占短聊、取消后迟到回调、重复批准、伪造主人、共享撤销、私聊隔离、暂停/恢复、协议握手、受伤物理与原内容回归。未改寻路规划或执行，不重复寻路慢批。</p><details><summary>展开本次消息调度与共享功能的单元用例</summary><input id="filter" placeholder="输入关键词过滤测试，例如 restart、late、approval"><div class="scroll"><table id="cases"><tr><th>测试类</th><th>场景</th><th>结果</th></tr>@@CASE_ROWS@@</table></div></details></section>
<section id="live"><h2>04 / 真实模型语义抽样</h2><p>模型 <code>@@MODEL@@</code>，使用产品相同的共享系统提示、简化人设与任务快照。六条人工标注样例，单次请求上限 2048 tokens；不携带行动工具。</p><div class="scroll"><table><tr><th>输入</th><th>期望</th><th>模型行动提案</th><th>本次耗时</th><th>结果</th></tr>@@LIVE_ROWS@@</table></div><p class="muted">单模型、小样本、非流式离线探针。耗时仅描述本次请求，不是游戏内响应保证，也不是双客户端实测。误分类为闲聊仍不能执行世界动作。</p></section>
<section id="issues"><h2>05 / 发现的问题与修正记录</h2>@@ISSUES@@<p>报告保留失败与修正，不删测试、不加重试或跳过。原始 XML 和服务器日志留在本地 <code>build/shared-verification</code>；分享报告只包含经过筛选的结果，不含 Key 或个人配置。</p></section>
<section id="release"><h2>06 / 发布核对</h2><ul>@@STEPS@@</ul><div class="scroll"><table><tr><th>生产 JAR</th><th>字节</th><th>SHA-256</th><th>检查</th></tr>@@ARTIFACTS@@</table></div><p>核对项：新协议类、共享审批与历史标记、中英文资源、Forge SRG 重映射、击退速度修复常量，以及 ZIP 清单与源码一致性。Forge 和 Fabric 分别打包，版本号仍为 0.1.5，必须按校验值识别文件。</p><p class="callout"><b>尚未执行：</b>两个图形客户端完整联机实测，以及本次 Minecraft UI 的实际截图验收。测试服务器使用 Forge 47.4.10 / Fabric Loader 0.15.11；房主日常使用的 Forge 47.4.29 尚需实机验收。因此报告不宣称“永不卡死”或“所有界面已实机通过”。模型故障时请求会显示失败，监督持续繁忙时聊天仍可能等待。</p></section>
<footer>生成时间：@@DATE@@<br>报告生成时的 HEAD：@@COMMIT@@（发布包 release.json 记录最终源码提交）<br>Java / Gradle / properties / JSON 代码指纹：<code>@@FINGERPRINT@@</code><br>离线报告，无外部脚本或字体。完整结构化数据：<a href="shared-verification-results.json">shared-verification-results.json</a></footer>
</main><script>document.getElementById('filter').addEventListener('input',function(){const q=this.value.toLowerCase();document.querySelectorAll('.case').forEach(r=>r.hidden=!r.textContent.toLowerCase().includes(q));});</script></html>'''
    values = {'BRANCH': esc(result['branch']), 'DATE': esc(result['generated_at']), 'UNIT': total, 'GAME': passed_game,
              'LIVE': f"{sum(bool(c['passed']) for c in live)} / {len(live)}", 'UNIT_ROWS': unit_rows, 'GAME_ROWS': game_rows,
              'EARLIER_ROWS': earlier_rows, 'LIVE_ROWS': live_rows, 'CASE_ROWS': case_rows, 'MODEL': esc(result['live_model'].get('model', '未执行')),
              'CANDIDATES': candidates, 'ISSUES': investigation or '<p>尚无失败记录。</p>', 'STEPS': steps, 'ARTIFACTS': artifact_rows,
              'COMMIT': result['base_commit'], 'FINGERPRINT': result['code_fingerprint_sha256']}
    for key, value in values.items():
        content = content.replace('@@' + key + '@@', str(value))
    (ROOT / 'docs/shared-verification.html').write_text(content, encoding='utf-8')
    print(json.dumps({'units': total, 'gametests': passed_game, 'live_passed': sum(bool(c['passed']) for c in live)}, ensure_ascii=False))


if __name__ == '__main__':
    main()
