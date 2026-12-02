"""Build the published app from source without firmware, private keys or Gradle."""
from pathlib import Path
import json
import os
import tempfile
import xml.etree.ElementTree as ET
import zipfile
from common import ROOT, APP, sha, run, jtool, dependencies, parser


def main():
    p = parser(__doc__)
    p.add_argument('--sdk', default=os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT'))
    p.add_argument('--android-jar', help='Override SDK platforms/android-35/android.jar')
    p.add_argument('--build-tools', help='Override SDK build-tools/35.0.0')
    p.add_argument('--keystore', help='Optional local key for signing; never committed')
    p.add_argument('--alias', default='d11-wizard')
    p.add_argument('--store-pass-env', default='D11_STORE_PASSWORD')
    p.add_argument('--key-pass-env', default='D11_KEY_PASSWORD')
    args = p.parse_args()
    if not args.sdk and not (args.android_jar and args.build_tools):
        p.error('Set ANDROID_HOME or pass --sdk')
    sdk = Path(args.sdk or '.')
    android = Path(args.android_jar) if args.android_jar else sdk / 'platforms/android-35/android.jar'
    tools = Path(args.build_tools) if args.build_tools else sdk / 'build-tools/35.0.0'
    if not android.is_file():
        p.error('Android API 35 platform is missing')
    suffix = '.exe' if os.name == 'nt' else ''
    aapt, align = tools / ('aapt2' + suffix), tools / ('zipalign' + suffix)
    d8, signer = tools / 'lib/d8.jar', tools / 'lib/apksigner.jar'
    for file in [aapt, align, d8, signer]:
        if not file.is_file():
            p.error('Missing Android Build Tools 35.0.0 file: ' + str(file))
    java, javac = jtool('java', args.jdk), jtool('javac', args.jdk)
    if args.keystore:
        if not Path(args.keystore).is_file():
            p.error('Signing keystore does not exist')
        if not os.environ.get(args.store_pass_env) or not os.environ.get(args.key_pass_env):
            p.error('Set both signing-password environment variables before signing')
    libraries = dependencies()
    build = ROOT / 'build'
    build.mkdir(exist_ok=True)
    work = Path(tempfile.mkdtemp(prefix='apk-', dir=build))
    classes, dex = work / 'classes', work / 'dex'
    classes.mkdir(); dex.mkdir()
    sources = sorted((APP / 'src').rglob('*.java'))
    run(javac, '--release', '8', '-encoding', 'UTF-8', '-classpath',
        os.pathsep.join(map(str, [android, *libraries])), '-d', classes, *sources)
    resources = work / 'resources.zip'
    run(aapt, 'compile', '--dir', APP / 'res', '-o', resources)
    unsigned = work / 'unsigned.apk'
    run(aapt, 'link', '-o', unsigned, '--manifest', APP / 'AndroidManifest.xml', '-I', android, resources)
    run(java, '-cp', d8, 'com.android.tools.r8.D8', '--release', '--min-api', '31',
        '--lib', android, '--output', dex, *sorted(classes.rglob('*.class')), *libraries)
    with zipfile.ZipFile(unsigned, 'a', compression=zipfile.ZIP_DEFLATED) as archive:
        archive.write(dex / 'classes.dex', 'classes.dex')
        for file in sorted((APP / 'assets').rglob('*')):
            if file.is_file():
                archive.write(file, 'assets/' + file.relative_to(APP / 'assets').as_posix())
    aligned = work / 'aligned.apk'
    run(align, '-f', '-p', '4', unsigned, aligned)
    target = build / ('D11-Full-Controls-Wizard-0.1.0.apk' if args.keystore else 'D11-Full-Controls-Wizard-0.1.0-unsigned.apk')
    certificate = None
    if args.keystore:
        run(java, '-jar', signer, 'sign', '--ks', args.keystore, '--ks-key-alias', args.alias,
            '--ks-pass', 'env:' + args.store_pass_env, '--key-pass', 'env:' + args.key_pass_env,
            '--out', target, aligned)
        certificate = run(java, '-jar', signer, 'verify', '--verbose', '--print-certs', target)
    else:
        target.write_bytes(aligned.read_bytes())
    run(align, '-c', '-p', '4', target)
    badging = run(aapt, 'dump', 'badging', target)
    if "name='local.d11.wizard' versionCode='1' versionName='0.1.0'" not in badging:
        raise ValueError('Package/version mismatch')
    for version in ['v26', 'v33']:
        xml = run(aapt, 'dump', 'xmltree', target, '--file', 'res/mipmap-anydpi-' + version + '/ic_launcher.xml')
        if 'E: adaptive-icon' not in xml or version == 'v33' and 'E: monochrome' not in xml:
            raise ValueError('Missing adaptive launcher icon')
    namespace = '{http://schemas.android.com/apk/res/android}'
    manifest = ET.parse(APP / 'AndroidManifest.xml').getroot()
    permissions = sorted(item.get(namespace + 'name') for item in manifest.findall('uses-permission'))
    if 'android.permission.INTERNET' in permissions:
        raise ValueError('Unexpected network permission')
    with zipfile.ZipFile(target) as archive:
        if archive.testzip() or len(archive.namelist()) != len(set(archive.namelist())):
            raise ValueError('Invalid APK archive')
        if any(n.endswith(('.bin', '.dat', '.keystore', '.jks')) for n in archive.namelist()):
            raise ValueError('Forbidden firmware/key file in APK')
    inputs = [APP / 'AndroidManifest.xml', ROOT / 'dependencies.lock.json', *sources,
              *sorted((APP / 'assets').rglob('*')), *sorted((APP / 'res').rglob('*'))]
    report = dict(version='0.1.0', apk=target.name, sha256=sha(target.read_bytes()),
                  signed=bool(args.keystore), package='local.d11.wizard', permissions=permissions,
                  input_sha256={f.relative_to(ROOT).as_posix(): sha(f.read_bytes()) for f in inputs if f.is_file()},
                  classes_dex_sha256=sha((dex / 'classes.dex').read_bytes()),
                  firmware_required_to_build=False, controller_operations=False)
    (build / 'build-report.json').write_text(json.dumps(report, indent=2) + '\n', encoding='utf-8')
    print(json.dumps({k: v for k, v in report.items() if k != 'input_sha256'}, indent=2))
    if not args.keystore:
        print('Unsigned build: sign with your own key before installing. Official release APKs use the maintainer key.')


if __name__ == '__main__':
    main()
