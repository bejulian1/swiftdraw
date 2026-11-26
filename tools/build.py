#!/usr/bin/env python3
"""Compile and package SwiftDraw using only cached dependencies."""

import hashlib
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

import env


def main():
    env.BUILD.mkdir(parents=True, exist_ok=True)
    sources = sorted((env.ROOT / 'src/main/java').rglob('*.java'))
    resources = env.ROOT / 'src/main/resources'
    java = env.jdk() / 'bin'
    artifact = env.BUILD / env.JAR_NAME
    with TemporaryDirectory(dir=env.BUILD) as temporary:
        scratch = Path(temporary)
        classes = scratch / 'classes'
        classes.mkdir()
        subprocess.run([
            str(java / 'javac'), *env.JAVAC_FLAGS,
            '-classpath', env.classpath(scratch), '-d', str(classes), *map(str, sources),
        ], check=True)

        entries = {'LICENSE': env.ROOT / 'LICENSE'}
        for directory in (classes, resources):
            for source in directory.rglob('*'):
                if source.is_file():
                    entries[source.relative_to(directory).as_posix()] = source
        packaged = scratch / env.JAR_NAME
        with ZipFile(packaged, 'w') as archive:
            for name, path in sorted(entries.items()):
                entry = ZipInfo(name)
                entry.create_system = 3
                entry.external_attr = 0o100644 << 16
                archive.writestr(entry, path.read_bytes(), compress_type=ZIP_DEFLATED)
        packaged.replace(artifact)

    with artifact.open('rb') as stream:
        digest = hashlib.file_digest(stream, 'sha256').hexdigest()
    print(f'{artifact}  {digest}')


if __name__ == '__main__':
    try:
        main()
    except subprocess.CalledProcessError as error:
        raise SystemExit(error.returncode) from error
