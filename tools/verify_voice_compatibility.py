"""Exercise the shipped voice configuration against both actual production JARs in temporary instances."""
from pathlib import Path
import hashlib
import json
import shutil
import sys
import tempfile
import tomllib

ROOT = Path(__file__).resolve().parents[1]
VOICE = ROOT.parent / 'Numen-voice'
PORTABLE = VOICE / 'releases/current/NumenVoice'


def main():
    # Source shipped with the EXE must still match the code whose frozen self-test was run.
    hashes = {}
    for name in ['configure.py', 'voices.py', 'service.py']:
        data = (PORTABLE / 'source' / name).read_bytes()
        assert data == (VOICE / 'numen_voice' / name).read_bytes(), name
        hashes[name] = hashlib.sha256(data).hexdigest()
    sys.path.insert(0, str(PORTABLE / 'source'))
    import configure
    catalog = json.loads((PORTABLE / '_internal/assets/edge-voices.json').read_text(encoding='utf-8'))
    results = []
    with tempfile.TemporaryDirectory(prefix='numen-voice-compat-') as scratch:
        for loader, filename in [('forge', 'numen-forge-1.20.1-0.1.5-all.jar'),
                                 ('fabric', 'numen-fabric-1.20.1-0.1.5.jar')]:
            game = Path(scratch) / loader
            (game / 'mods').mkdir(parents=True)
            jar = ROOT / 'build/release' / loader / filename
            shutil.copy2(jar, game / 'mods' / filename)
            result = configure.configure(game, backup_root=Path(scratch) / 'backups' / loader,
                                         check_running=False, bind_unbound=False, catalog=catalog)
            assert result.imported == len(catalog)
            local = json.loads((game / 'config/numen/client/local_voice.json').read_text(encoding='utf-8'))
            assert local['url'] == 'http://127.0.0.1:8890/v1' and local['enabled']
            if loader == 'forge':
                stt = tomllib.loads((game / 'config/numen_api-common.toml').read_text(encoding='utf-8'))['stt']
                assert stt['base_url'] == local['url']
            else:
                stt = json.loads((game / 'config/numen.json').read_text(encoding='utf-8'))
                assert stt['sttBaseUrl'] == local['url']
            assert not (game / 'config/numen/server/provider').exists()
            assert not (game / 'config/numen/server/keys').exists()
            results.append(dict(loader=loader, imported=result.imported,
                                sha256=hashlib.sha256(jar.read_bytes()).hexdigest(), passed=True))
    frozen = json.loads((ROOT / 'build/voice-chat-separation-selftest-network/NumenVoice/selftest-result.json').read_text())
    assert frozen['configuration'] == frozen['loopback_api'] == frozen['offline_recognition'] == 'PASS'
    report = dict(frozen_selftest=frozen, production_jars=results, source_hashes=hashes,
                  first_selftest='sandbox loopback socketpair blocked; same EXE passed with loopback permission',
                  private_game_directories_modified=False, live_edge_synthesis='not_run')
    out = ROOT / 'build/shared-verification/voice-compatibility.json'
    out.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8')
    print(json.dumps(report, ensure_ascii=False))


if __name__ == '__main__':
    main()
