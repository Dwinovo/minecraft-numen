"""Create the exact folder to send to friends, with matching mod, voice runtime and source."""
from pathlib import Path
import hashlib
import io
import json
import shutil
import subprocess
import sys
import zipfile

REPO = Path(__file__).resolve().parents[1]
ROOT = REPO.parent / 'Numen-voice'
OUT = ROOT / 'releases'


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def stage_docs():
    """Source guides live one level below reports; portable guides live alongside them."""
    (ROOT / 'docs/lan').mkdir(parents=True, exist_ok=True)
    for source in (REPO / 'docs/lan').glob('*.md'):
        original = source.read_text(encoding='utf-8')
        portable = original.replace('](../shared-verification.html)', '](shared-verification.html)')
        (ROOT / 'docs' / source.name).write_text(portable, encoding='utf-8')
        shutil.copy2(source, ROOT / 'docs/lan' / source.name)
    for name in ['shared-verification.html', 'shared-verification-results.json',
                 'shared-ui-verification.html', 'shared-ui-verification-results.json']:
        shutil.copy2(REPO / 'docs' / name, ROOT / 'docs' / name)


def main():
    stage_docs()
    mod = REPO / 'build/release/forge/numen-forge-1.20.1-0.1.5-all.jar'
    with zipfile.ZipFile(mod) as z:
        features = json.loads(z.read('numen_lan_features.json'))
        assert all(features.get(flag) for flag in ('publicChatSwitch', 'sharedSpeech', 'selectableLocalVoices',
                                                   'scaledKnockback', 'scrollableCompanionEditor',
                                                   'prioritizedMessages', 'resumableGoals', 'sharedConversationHistory',
                                                   'ownerActionApproval', 'supervisionPriorityChat', 'sharedGuestNameRendering',
                                                   'taskBoard', 'boundedMemorySummary', 'continuousThreatTracking'))
        assert features['protocol'] == 10
        embedded = next(n for n in z.namelist() if n.endswith('.jar') and 'numen_api-forge' in n)
        api = z.read(embedded)
    with zipfile.ZipFile(io.BytesIO(api)) as z:
        assert 'com/dwinovo/numen/api/brain/PublicChat.class' in z.namelist()
        for name in ['brain/SharedChatBook', 'brain/SharedChatReply', 'client/agent/SharedViews',
                     'network/payload/SharedViewPayload', 'network/payload/SharedControlPayload',
                     'brain/TaskPlan', 'client/screen/TaskBoardView']:
            assert 'com/dwinovo/numen/api/' + name + '.class' in z.namelist()
        assert 'com/dwinovo/numen/api/client/voice/SharedSpeech.class' in z.namelist()
        language = json.loads(z.read('assets/numen_api/lang/zh_cn.json'))
        assert language['numen.sharing.approve'] == '批准行动'
        assert language['numen.public_chat.label'] == '公开聊天'
        assert 'numen.goal.paused' in language and 'numen.cmd.input.now' in language
        assert 'numen.cause.llm.invalid_reply' in language
        assert 'com/dwinovo/numen/api/agent/inbox/MessagePolicy.class' in z.namelist()
        assert b'reply_checkpoint' in z.read('com/dwinovo/numen/api/agent/loop/AgentLoop.class')
        # Production Forge bytecode must call SRG methods, not development-only vanilla names.
        body = z.read('com/dwinovo/numen/api/brain/PublicChat.class')
        assert b'm_6846_' in body and b'getPlayerList' not in body
    folder = OUT / 'Numen-LAN-Windows'
    folder.mkdir(exist_ok=True)
    (folder / 'mods').mkdir(exist_ok=True)
    shutil.copy2(mod, folder / 'mods' / mod.name)
    shutil.copytree(OUT / 'current/NumenVoice', folder / 'NumenVoice', dirs_exist_ok=True)
    shutil.copytree(ROOT / 'docs', folder / 'docs', dirs_exist_ok=True)
    overview = (ROOT / 'docs/README.md').read_text(encoding='utf-8')
    for guide in ['HOST-GUIDE.md', 'FRIEND-GUIDE.md', 'DEVELOPMENT.md']:
        overview = overview.replace('](' + guide + ')', '](docs/' + guide + ')')
    (folder / 'README.md').write_text(overview, encoding='utf-8')
    sources = folder / 'source'
    sources.mkdir(exist_ok=True)
    # Only tracked source and new, non-ignored source files; never .git or local build caches.
    listed = subprocess.check_output(['git', 'ls-files', '-z', '--cached', '--others', '--exclude-standard'], cwd=REPO)
    paths = sorted(set(p.decode('utf-8') for p in listed.split(b'\0') if p))
    source_zip = sources / 'minecraft-numen-source.zip'
    with zipfile.ZipFile(source_zip, 'w', zipfile.ZIP_DEFLATED, compresslevel=6) as z:
        for name in paths:
            p = (REPO / name).resolve()
            p.relative_to(REPO.resolve())
            if p.is_file(): z.write(p, 'minecraft-numen/' + name)
    commit = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=REPO, text=True).strip()
    branch = subprocess.check_output(['git', 'branch', '--show-current'], cwd=REPO, text=True).strip()
    manifest = {'minecraft': '1.20.1', 'loader': 'Forge', 'numen_version': '0.1.5', 'base_commit': commit,
        'branch': branch, 'source_commit': commit, 'protocol': 10,
        'local_changes_included': bool(subprocess.check_output(['git', 'status', '--porcelain'], cwd=REPO).strip()), 'public_chat_default': False,
        'voice_port': 8890, 'mod_file': mod.name, 'mod_sha256': sha(mod), 'source_sha256': sha(source_zip),
        'contains_host_credentials': False, 'validation': json.loads((ROOT / 'build/metadata/validation.json').read_text(encoding='utf-8'))}
    (folder / 'release.json').write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding='utf-8')
    for name in ['LICENSE', 'licenses/GPL-3.0.txt', 'licenses/ASSETS.txt']:
        target = sources / Path(name).name
        shutil.copy2(REPO / name, target)
    files = sorted(p for p in folder.rglob('*') if p.is_file() and p != folder / 'checksums.sha256')
    for path in files:
        parts = tuple(p.lower() for p in path.relative_to(folder).parts)
        if any(p in ['runtime', 'backups', '.git', 'settings.json', 'credentials.dpapi'] for p in parts) or path.suffix.lower() in ['.log', '.dpapi']:
            raise RuntimeError('Private file in release: ' + str(path))
    checksums = '\n'.join(sha(p) + '  ' + p.relative_to(folder).as_posix() for p in files) + '\n'
    (folder / 'checksums.sha256').write_text(checksums, encoding='utf-8')
    archive = OUT / 'Numen-LAN-Windows.zip'
    with zipfile.ZipFile(archive, 'w', zipfile.ZIP_DEFLATED, compresslevel=6) as z:
        for path in sorted(p for p in folder.rglob('*') if p.is_file()):
            z.write(path, 'Numen-LAN-Windows/' + path.relative_to(folder).as_posix())
    archive.with_suffix('.sha256.txt').write_text(sha(archive) + '  ' + archive.name + '\n', encoding='ascii')
    print('Complete LAN package: ' + str(archive))
    print('MiB: ' + str(round(archive.stat().st_size / 1048576, 1)))
    print('Mod SHA256: ' + manifest['mod_sha256'])


if __name__ == '__main__':
    if sys.argv[1:] == ['--stage-docs']:
        stage_docs()
        print('Staged portable guides and reports')
    elif not sys.argv[1:]:
        main()
    else:
        raise SystemExit('Usage: package_numen_lan.py [--stage-docs]')
