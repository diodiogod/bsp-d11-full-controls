"""Standalone build helpers. No controller access or research-workspace imports."""
from pathlib import Path
import argparse
import hashlib
import io
import json
import os
import shutil
import subprocess
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / 'android-wizard'


def sha(data):
    return hashlib.sha256(data).hexdigest()


def run(*args):
    result = subprocess.run([str(a) for a in args], capture_output=True,
                            encoding='utf-8', errors='replace')
    if result.returncode:
        raise RuntimeError(result.stdout + result.stderr)
    return result.stdout.strip()


def jtool(name, jdk=None):
    folder = jdk or os.environ.get('JAVA_HOME')
    if folder:
        path = Path(folder) / 'bin' / (name + ('.exe' if os.name == 'nt' else ''))
        if not path.is_file():
            raise ValueError('Missing JDK executable: ' + str(path))
        return path
    path = shutil.which(name)
    if not path:
        raise ValueError('Install JDK 17 or newer and set JAVA_HOME')
    return path


def dependencies():
    """Download only locked upstream artifacts; validate cache and extracted jars."""
    cache = ROOT / '.cache' / 'dependencies'
    cache.mkdir(parents=True, exist_ok=True)
    result = []
    lock = json.loads((ROOT / 'dependencies.lock.json').read_text(encoding='utf-8'))
    for item in lock['dependencies']:
        name = item['file']
        if Path(name).name != name or not item['url'].startswith('https://'):
            raise ValueError('Invalid dependency lock entry')
        path = cache / name
        data = path.read_bytes() if path.exists() else b''
        if sha(data) != item['sha256']:
            print('Fetching ' + name, flush=True)
            with urllib.request.urlopen(item['url'], timeout=60) as response:
                data = response.read(10 * 1024 * 1024 + 1)
            if len(data) > 10 * 1024 * 1024 or sha(data) != item['sha256']:
                raise ValueError('Upstream dependency checksum mismatch: ' + name)
            temporary = path.with_suffix(path.suffix + '.partial')
            temporary.write_bytes(data)
            temporary.replace(path)
        if item.get('member'):
            with zipfile.ZipFile(io.BytesIO(data)) as archive:
                jar = archive.read(item['member'])
            target = path.with_suffix('.jar')
        else:
            jar, target = data, path
        if sha(jar) != item['jar_sha256']:
            raise ValueError('Dependency jar checksum mismatch: ' + name)
        if target != path:
            target.write_bytes(jar)
        result.append(target)
    return result


def parser(description):
    p = argparse.ArgumentParser(description=description)
    p.add_argument('--jdk', help='JDK home; defaults to JAVA_HOME or PATH')
    return p
