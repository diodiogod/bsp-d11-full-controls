"""Offline host tests. No Bluetooth, attached controller or flashing required."""
from pathlib import Path
import hashlib
import io
import json
import os
import subprocess
import sys
import tempfile
import zipfile
from common import ROOT, APP, sha, run, jtool, dependencies, parser


def main():
    p = parser(__doc__)
    p.add_argument('--stock', default=os.environ.get('D11_TEST_STOCK'),
                   help='Optional complete supported original snapshot ZIP; never uploaded')
    args = p.parse_args()
    env = dict(os.environ)
    if args.stock:
        env['D11_TEST_STOCK'] = str(Path(args.stock).resolve())
    # The Python suite transparently skips supported-firmware tests without an input.
    subprocess.run([sys.executable, '-m', 'unittest', 'discover', '-s', 'tests', '-v'],
                   cwd=ROOT / 'firmware-tool', env=env, check=True)
    libraries = dependencies()
    gson = libraries[0]
    build = ROOT / 'build'
    build.mkdir(exist_ok=True)
    work = Path(tempfile.mkdtemp(prefix='tests-', dir=build))
    vectors, host, generated, data = [work / n for n in ['vectors', 'classes', 'generated', 'synthetic']]
    for folder in [vectors, host, generated, data]:
        folder.mkdir()
    if args.stock:
        from make_vectors import create
        count = create(vectors, Path(args.stock).resolve())
        print('Generated ' + str(count) + ' private integration vectors', flush=True)
    else:
        sys.path.insert(0, str(ROOT / 'firmware-tool'))
        from d11patch import core
        raw = bytes(core.SIZE)
        manifest = dict(format='d11_readback_snapshot_v1', scope_start=0,
                        scope_end_exclusive=core.SIZE, verified_start=0,
                        verified_end_exclusive=core.SIZE, verified_bytes=core.SIZE,
                        unverified_prefix_bytes=0, unverified_suffix_bytes=0,
                        metadata_gate_known=True, low_metadata_readable=True,
                        range_finished=True, entire_stock_file_range_read=True,
                        data_file_sha256=sha(raw), verified_range_sha256=sha(raw),
                        device_binding_sha256=sha(b'synthetic test pairing'))
        stream = io.BytesIO()
        with zipfile.ZipFile(stream, 'w') as archive:
            archive.writestr('manifest.json', json.dumps(manifest))
            archive.writestr('flash-range.bin', raw)
        (vectors / 'unsupported.zip').write_bytes(stream.getvalue())
        (vectors / 'invalid.zip').write_bytes(b'not a zip')
        (vectors / 'cases.json').write_text(json.dumps(dict(cases=[
            dict(name='unsupported', expected='reject'), dict(name='invalid', expected='reject')])) + '\n')
    wizard = APP / 'src/local/d11/wizard'
    names = ['StrictJson', 'PatchCore', 'ConsentGate', 'AdaptiveEta', 'InputChecks',
             'WizardJobs', 'WizardRules']
    sources = [wizard / (name + '.java') for name in names]
    sources += [wizard / 'install' / (name + '.java') for name in
                ['TrialTransfer', 'TrialEntryGate', 'TrialIdentity', 'InstallPolicy']]
    sources += [APP / 'src/local/d11/inspector' / (name + '.java') for name in
                ['FirmwareCheck', 'ReadOnlyProtocol', 'BackupProbe', 'KeepAwakePulse',
                 'FlashSnapshot', 'SnapshotStore']]
    full = bytes((i * 37 + 11) & 255 for i in range(195340))
    stock = bytes((i * 17 + 3) & 255 for i in range(195340))
    for name, payload in [('full-normal.bin', full), ('stock-normal.bin', stock)]:
        (data / name).write_bytes(payload)
    (generated / 'TrialImages.java').write_text(
        'package local.d11.wizard.install; public class TrialImages {'
        'public static final String FULL_SHA="' + sha(full) + '",STOCK_SHA="' + sha(stock) + '";}')
    sources += sorted((APP / 'tests').glob('*.java')) + sorted(generated.glob('*.java'))
    run(jtool('javac', args.jdk), '--release', '8', '-encoding', 'UTF-8', '-cp', gson,
        '-d', host, *sources)
    java, cp = jtool('java', args.jdk), str(host) + os.pathsep + str(gson)
    profile = APP / 'assets/patch-profile.json'
    for name, inputs in [
        ('WizardCoreTest', [profile, sha(profile.read_bytes()), vectors]),
        ('TrialTransferTest', [data, work / 'native.tsv', work / 'original.tsv']),
        ('TrialEntryGateTest', []), ('SnapshotTest', [work / 'snapshots'])]:
        print(run(java, '-cp', cp, name, *inputs), flush=True)
    print('PASS: public host suites. Transfer/snapshot data is synthetic; no hardware validation is inferred.')


if __name__ == '__main__':
    main()
