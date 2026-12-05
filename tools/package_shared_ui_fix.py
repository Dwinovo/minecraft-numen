"""Publish the verified stable UI fix; leave loaded game instances untouched."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--voice-root', type=Path, required=True)
    args = parser.parse_args()
    if subprocess.check_output(['git', 'status', '--porcelain'], cwd=ROOT).strip():
        raise RuntimeError('Commit the verified source and reports before packaging')
    report = json.loads((ROOT / 'docs/shared-ui-verification-results.json').read_text(encoding='utf-8'))
    assert len(report['games']) == 3 and all(r['passed'] for r in report['games'])
    assert report['games'][0]['required'] > 4, 'Handshake-only selection is not a shared-chat test run'
    assert all(r['tests'] and not (r['failures'] or r['errors'] or r['skipped']) for r in report['units'])
    assert len(report['artifacts']) == 2
    commit = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=ROOT, text=True).strip()
    releases = args.voice_root.resolve() / 'releases'
    folder = releases / 'shared-ui-fix'
    folder.mkdir(parents=True, exist_ok=True)
    for artifact in report['artifacts']:
        source = ROOT / 'build/release' / artifact['loader'] / artifact['name']
        assert sha(source) == artifact['sha256']
        dest = folder / artifact['loader'] / artifact['name']
        dest.parent.mkdir(exist_ok=True)
        shutil.copy2(source, dest)
    for name in ['shared-ui-verification.html', 'shared-ui-verification-results.json',
                 'shared-verification.html', 'shared-verification-results.json']:
        target = folder / 'docs' / name
        target.parent.mkdir(exist_ok=True)
        shutil.copy2(ROOT / 'docs' / name, target)
    shutil.copytree(ROOT / 'docs/lan', folder / 'docs/lan', dirs_exist_ok=True)
    evidence = folder / 'evidence'
    evidence.mkdir(exist_ok=True)
    for name in ['shared-ui-targeted.log', 'shared-ui-targeted-invalid-selection.log',
                 'shared-ui-full-forge.log', 'shared-ui-full-fabric.log']:
        shutil.copy2(ROOT / 'build' / name, evidence / name)
    shutil.copy2(ROOT / 'numen-api/common/build/test-results/test/TEST-com.dwinovo.numen.api.client.screen.chat.SharedBubbleRenderingTest.xml', evidence)
    source = folder / 'source/minecraft-numen-source.zip'
    source.parent.mkdir(exist_ok=True)
    source.write_bytes(subprocess.check_output(
        ['git', 'archive', '--format=zip', '--prefix=minecraft-numen/', 'HEAD'], cwd=ROOT))
    with zipfile.ZipFile(source) as z:
        assert z.testzip() is None
        for name in z.namelist():
            assert not name.endswith(('.key', '.pem', '/.env')), 'Credential-shaped file in source archive'
        assert z.read('minecraft-numen/docs/shared-ui-verification.html') == (folder / 'docs/shared-ui-verification.html').read_bytes()
    for name in ['LICENSE', 'licenses/GPL-3.0.txt', 'licenses/ASSETS.txt']:
        target = folder / name
        target.parent.mkdir(exist_ok=True)
        shutil.copy2(ROOT / name, target)
    (folder / 'README.md').write_text('''# Numen stable shared-chat UI fix · Minecraft 1.20.1

Both host and friends must fully exit Minecraft, then replace Numen with the JAR
for their loader: forge/ or fabric/. Do not install both. Remove the previous
Numen JAR from mods. The version remains 0.1.5; use release.json and SHA-256.

Voice tools are unchanged. This patch does not automatically change the memory
summarization policy. Read docs/shared-ui-verification.html for the root cause,
software tests, remaining limits and memory diagnosis. Source and licenses are
included. No game directory or loaded JAR is modified by this packaging tool.
''', encoding='utf-8', newline='\n')
    manifest = dict(source_commit=commit, tested_code_commit=report['source'], protocol=10,
                    branch=report['branch'], artifacts=report['artifacts'], source_sha256=sha(source),
                    contains_host_credentials=False, graphical_acceptance=report['graphicalAcceptance'],
                    memory_policy_changed=False)
    (folder / 'release.json').write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding='utf-8', newline='\n')
    files = sorted(p for p in folder.rglob('*') if p.is_file() and p.name != 'checksums.sha256')
    (folder / 'checksums.sha256').write_text(''.join(sha(p) + '  ' + p.relative_to(folder).as_posix() + '\n' for p in files), encoding='utf-8', newline='\n')
    archive = releases / 'Numen-Shared-UI-Fix-1.20.1.zip'
    with zipfile.ZipFile(archive, 'w', zipfile.ZIP_DEFLATED, compresslevel=6) as z:
        for p in sorted(p for p in folder.rglob('*') if p.is_file()):
            z.write(p, 'Numen-Shared-UI-Fix/' + p.relative_to(folder).as_posix())
    with zipfile.ZipFile(archive) as z:
        assert z.testzip() is None
        for line in z.read('Numen-Shared-UI-Fix/checksums.sha256').decode().splitlines():
            expected, name = line.split('  ', 1)
            assert hashlib.sha256(z.read('Numen-Shared-UI-Fix/' + name)).hexdigest() == expected
    archive.with_suffix('.sha256.txt').write_text(sha(archive) + '  ' + archive.name + '\n', encoding='ascii')
    for artifact in report['artifacts']:
        target = releases / 'mods' / artifact['loader'] / artifact['name']
        target.parent.mkdir(parents=True, exist_ok=True)
        if target.exists() and sha(target) != artifact['sha256']:
            backup = releases / 'archive' / ('before-ui-fix-' + sha(target)[:12]) / artifact['loader'] / target.name
            backup.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(target, backup)
        shutil.copy2(folder / artifact['loader'] / artifact['name'], target)
    voice_docs = args.voice_root.resolve() / 'docs'
    voice_docs.mkdir(exist_ok=True)
    for name in ['shared-ui-verification.html', 'shared-ui-verification-results.json']:
        shutil.copy2(ROOT / 'docs' / name, voice_docs / name)
    shutil.copytree(ROOT / 'docs/lan', voice_docs / 'lan', dirs_exist_ok=True)
    for name in ['HOST-GUIDE.md', 'FRIEND-GUIDE.md']:
        shutil.copy2(ROOT / 'docs/lan' / name, voice_docs / name)
    print(json.dumps(dict(archive=str(archive), sha256=sha(archive), source_commit=commit, files=len(files)), ensure_ascii=False))


if __name__ == '__main__':
    main()
