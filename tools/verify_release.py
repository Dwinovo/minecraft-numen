"""Check production mapping, embedded features, archive integrity and source identity."""
import argparse
import hashlib
import io
import json
import posixpath
import re
from pathlib import Path
import struct
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[1]
EVIDENCE = ROOT / 'build/shared-verification'
VOICE = ROOT.parent / 'Numen-voice'


def sha(data):
    return hashlib.sha256(data).hexdigest()


def document_links(archive, name):
    for target in re.findall(r'\]\(([^)\s]+)\)', archive.read(name).decode('utf-8')):
        if target.startswith(('https://', 'http://', '#', 'mailto:')): continue
        path = target.split('#', 1)[0]
        resolved = posixpath.normpath(posixpath.join(posixpath.dirname(name), path))
        assert resolved in archive.namelist(), (name, target, 'broken packaged link')


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--packages', action='store_true')
    args = parser.parse_args()
    artifacts = []
    for loader, filename in [('forge','numen-forge-1.20.1-0.1.5-all.jar'),('fabric','numen-fabric-1.20.1-0.1.5.jar')]:
        p = ROOT / 'build/release' / loader / filename
        data = p.read_bytes()
        with zipfile.ZipFile(io.BytesIO(data)) as mod:
            assert mod.testzip() is None
            features = json.loads(mod.read('numen_lan_features.json'))
            assert features['protocol'] == 10
            for flag in ['sharedConversationHistory','ownerActionApproval','supervisionPriorityChat','scaledKnockback',
                         'sharedGuestNameRendering','taskBoard','boundedMemorySummary','continuousThreatTracking']:
                assert features[flag], flag
            api_name = next(n for n in mod.namelist() if n.endswith('.jar') and 'numen_api-' + loader in n)
            with zipfile.ZipFile(io.BytesIO(mod.read(api_name))) as api:
                assert api.testzip() is None
                for name in ['brain/SharedChatBook','brain/SharedChatReply','client/agent/SharedViews',
                             'network/payload/SharedViewPayload','network/payload/SharedControlPayload',
                             'brain/TaskPlan','client/screen/TaskBoardView']:
                    assert api.read('com/dwinovo/numen/api/' + name + '.class')[:4] == b'\xca\xfe\xba\xbe'
                for language in ['zh_cn','en_us']:
                    lang = json.loads(api.read('assets/numen_api/lang/' + language + '.json'))
                    for key in ['numen.sharing.approve','numen.sharing.state.AWAITING_OWNER','numen.sharing.detail.supervision_first',
                                'numen.tasks.title','numen.tasks.phase.BODY','numen.cause.llm.output_limit',
                                'numen.sharing.history','numen.sharing.reply_to']:
                        assert key in lang, (language,key)
                policy = api.read('com/dwinovo/numen/api/agent/inbox/MessagePolicy.class')
                assert b'QUESTIONS' not in policy
                for phrase in ['你在干什么','先别挖','先别打']:
                    assert phrase.encode('utf-8') not in policy, 'legacy semantic priority heuristic in production jar'
                model = api.read('com/dwinovo/numen/api/brain/CompanionLoop.class')
                assert b'shared_chat.json' in model and b'yieldSharedChat' in model
                assert b'task_plan.json' in model
                assert b'maxOutputTokens' in api.read('com/dwinovo/numen/api/agent/loop/ModelRequest.class')
                assert b'contextChanged' in api.read('com/dwinovo/numen/api/agent/memory/Compactor.class')
                assert b'bubbleNameColor' in api.read('com/dwinovo/numen/api/client/screen/chat/ChatView.class')
                assert b'sharedOnly' in api.read('com/dwinovo/numen/api/client/screen/chat/ChatView.class')
                assert b'openSharedHistory' in api.read('com/dwinovo/numen/api/client/screen/NumenScreen.class')
                assert b'reasoning_options' in api.read('com/dwinovo/numen/api/agent/llm/EndpointResolver.class')
                assert b'chat_template_kwargs' in api.read('com/dwinovo/numen/api/agent/provider/OpenAIProvider.class')
                assert struct.pack('>d',8000.0) in api.read('com/dwinovo/numen/api/entity/FakeClient.class')
                if loader == 'forge':
                    for name in ['PublicChat','SharedCompanions']:
                        code = api.read('com/dwinovo/numen/api/brain/' + name + '.class')
                        assert b'm_6846_' in code and b'getPlayerList' not in code, 'development mapping in production jar'
            assert not any('/gametest/' in name for name in mod.namelist())
            assert not any(name.endswith('/bt.lua') for name in mod.namelist()), 'paused BT experiment leaked into stable release'
        artifacts.append({'name': loader + '/' + filename,'bytes':len(data),'sha256':sha(data),'passed':True})
    EVIDENCE.mkdir(parents=True, exist_ok=True)
    (EVIDENCE / 'artifacts.json').write_text(json.dumps(artifacts,indent=2),encoding='utf-8')
    if args.packages:
        for artifact in artifacts:
            standalone = VOICE / 'releases/mods' / artifact['name']
            assert sha(standalone.read_bytes()) == artifact['sha256'], 'standalone mod copy differs from verified production jar'
        archive = VOICE / 'releases/Numen-LAN-Windows.zip'
        data = archive.read_bytes()
        assert archive.with_suffix('.sha256.txt').read_text().split()[0] == sha(data)
        with zipfile.ZipFile(io.BytesIO(data)) as z:
            assert z.testzip() is None
            prefix = 'Numen-LAN-Windows/'
            manifest = json.loads(z.read(prefix+'release.json'))
            assert manifest['protocol'] == 10
            assert manifest['mod_sha256'] == sha(z.read(prefix+'mods/'+manifest['mod_file']))
            source = z.read(prefix+'source/minecraft-numen-source.zip')
            assert sha(source) == manifest['source_sha256']
            assert manifest['source_commit'] == subprocess.check_output(['git','rev-parse','HEAD'],cwd=ROOT,text=True).strip()
            checks = z.read(prefix+'checksums.sha256').decode().splitlines()
            for line in checks:
                digest, name = line.split('  ',1)
                assert sha(z.read(prefix+name)) == digest, name
            with zipfile.ZipFile(io.BytesIO(source)) as source_zip:
                assert source_zip.testzip() is None
                assert source_zip.read('minecraft-numen/docs/shared-verification.html') == z.read(prefix+'docs/shared-verification.html')
                assert source_zip.read('minecraft-numen/numen-api/common/src/main/java/com/dwinovo/numen/api/brain/SharedCompanions.java') == (
                    ROOT/'numen-api/common/src/main/java/com/dwinovo/numen/api/brain/SharedCompanions.java').read_bytes()
            for name in ['HOST-GUIDE.md','FRIEND-GUIDE.md']:
                assert z.read(prefix+'docs/'+name) == (VOICE/'docs'/name).read_bytes()
                assert z.read(prefix+'NumenVoice/'+name) == (VOICE/'docs'/name).read_bytes()
                document_links(z, prefix+'docs/'+name)
                document_links(z, prefix+'NumenVoice/'+name)
            assert z.read(prefix+'docs/shared-verification.html') == (ROOT/'docs/shared-verification.html').read_bytes()
        voice_zip = VOICE/'releases/Numen-Voice-Windows.zip'
        with zipfile.ZipFile(voice_zip) as z:
            assert z.testzip() is None
            assert z.read('NumenVoice/docs/shared-verification.html') == (ROOT/'docs/shared-verification.html').read_bytes()
            for name in ['HOST-GUIDE.md','FRIEND-GUIDE.md','README.md']:
                document_links(z, 'NumenVoice/'+name)
        assert voice_zip.with_suffix('.sha256.txt').read_text().split()[0] == sha(voice_zip.read_bytes())
        package_result = {'passed':True,'files_verified':len(checks),'lan_sha256':sha(data),
                          'voice_sha256':sha(voice_zip.read_bytes()),'source_commit':manifest['source_commit']}
        (EVIDENCE/'packages.json').write_text(json.dumps(package_result,indent=2),encoding='utf-8')
        print(json.dumps(package_result))
    else:
        print(json.dumps(artifacts))


if __name__ == '__main__':
    main()
