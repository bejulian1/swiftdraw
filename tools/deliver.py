#!/usr/bin/env python3
"""Validate the built release and atomically publish its JAR and SHA-256 manifest."""

import argparse
import hashlib
from pathlib import Path
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory

import env

MANIFEST = 'SWIFTDRAW-SHA256SUMS.txt'


def sha256(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--to', type=Path, default=env.ROOT / 'dist', help='parent directory for checksummed releases')
    target = parser.parse_args().to.expanduser().resolve()
    built = env.BUILD / env.JAR_NAME
    if not built.is_file():
        raise SystemExit(f'{built.name} is missing. Run tools/build.py first.')

    target.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=target, prefix='.swiftdraw-stage-') as temporary:
        staged = Path(temporary)
        jar = staged / env.JAR_NAME
        shutil.copyfile(built, jar)
        subprocess.run([sys.executable, str(env.ROOT / 'tools/test.py'), '--jar', str(jar)], check=True)
        digest = sha256(jar)
        checksum = f'{digest}  {jar.name}\n'
        (staged / MANIFEST).write_text(checksum, encoding='utf-8', newline='\n')

        # One directory rename publishes both files. The digest also lets concurrent deliveries converge.
        release = target / f'{jar.stem}-{digest}'
        staged.chmod(0o755)
        try:
            staged.rename(release)
        except OSError:
            if not release.is_dir():
                raise
            if sha256(release / jar.name) != digest or (release / MANIFEST).read_bytes() != checksum.encode('utf-8'):
                raise SystemExit(f'Existing release files differ at {release}.')

    print(release / jar.name)
    print(release / MANIFEST)


if __name__ == '__main__':
    try:
        main()
    except subprocess.CalledProcessError as error:
        raise SystemExit(error.returncode) from error
