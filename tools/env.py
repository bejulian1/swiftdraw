"""Locate the cached dependencies for the offline SwiftDraw build."""

import json
import os
from pathlib import Path
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
VERSION = '0.1.0'
JAR_NAME = f'swiftdraw-{VERSION}.jar'
API_JAR = 'fabric-api-0.164.0+26.3.jar'
BUILD = ROOT / 'build'
JAVAC_FLAGS = (
    '--release', '25', '-proc:none', '-encoding', 'UTF-8',
    '-Xlint:all,-serial,-processing,-classfile,-options', '-Werror',
)
CLIENT_PATH = Path('libraries/com/mojang/minecraft/26.3/minecraft-26.3-client.jar')
METADATA = (
    'net.minecraft/26.3.json',
    'org.lwjgl3/3.4.3.json',
    'net.fabricmc.fabric-loader/0.19.5.json',
    'net.fabricmc.intermediary/26.3.json',
)


def prism_folders():
    override = os.environ.get('SWIFTDRAW_PRISM_CACHE')
    if override:
        return (Path(override).expanduser(),)
    home = Path.home()
    return (
        Path(os.environ.get('XDG_DATA_HOME') or home / '.local/share') / 'PrismLauncher',
        home / '.var/app/org.prismlauncher.PrismLauncher/data/PrismLauncher',
        home / 'Library/Application Support/PrismLauncher',
        Path(os.environ.get('APPDATA') or home) / 'PrismLauncher',
    )


def prism_cache():
    for candidate in prism_folders():
        if (candidate / CLIENT_PATH).is_file():
            return candidate.resolve()
    raise SystemExit('Minecraft 26.3 client JAR is missing. Point SWIFTDRAW_PRISM_CACHE at its Prism cache.')


def jdk():
    override = os.environ.get('JAVA_HOME')
    if override:
        candidates = [Path(override).expanduser()]
    else:
        roots = (Path.home() / '.local/share/jdks', Path('/usr/lib/jvm'))
        candidates = [path for root in roots for path in sorted(root.glob('*25*'), reverse=True)]
    for candidate in candidates:
        if all((candidate / 'bin' / name).is_file() for name in ('java', 'javac')):
            return candidate.resolve()
    raise SystemExit('JDK 25 is missing. Set JAVA_HOME to its installation directory.')


def mod_folders(*caches):
    override = os.environ.get('SWIFTDRAW_MODS')
    if override:
        return (Path(override).expanduser(),)
    return (ROOT / 'libs', *(folder for cache in caches for layout in ('minecraft', '.minecraft')
                             for folder in sorted(cache.glob(f'instances/*/{layout}/mods'))))


def fabric_api(cache):
    for folder in mod_folders(cache):
        candidate = folder / API_JAR
        if candidate.is_file():
            return candidate
    raise SystemExit(f'{API_JAR} is missing. Place it in libs/ or point SWIFTDRAW_MODS at its mods folder.')


def classpath_libraries(cache):
    libraries = {}
    for name in METADATA:
        metadata = cache / 'meta' / name
        if not metadata.is_file():
            raise SystemExit(f'Prism metadata is missing: {metadata}')
        data = json.loads(metadata.read_text(encoding='utf-8'))
        for entry in data.get('libraries', ()):
            coordinate = entry['name'].split(':')
            if len(coordinate) != 3:
                continue
            group, artifact, version = coordinate
            path = (cache / 'libraries' / group.replace('.', '/') / artifact
                    / version / f'{artifact}-{version}.jar')
            if path.is_file():
                libraries[path] = None
    return list(libraries)


def nested_jars(archive_path, directory):
    directory.mkdir()
    with ZipFile(archive_path) as archive:
        manifest = json.loads(archive.read('fabric.mod.json'))
        paths = []
        for entry in manifest.get('jars', ()):
            name = entry['file']
            target = directory / Path(name).name
            target.write_bytes(archive.read(name))
            paths.append(target)
    return paths


def classpath(scratch):
    cache = prism_cache()
    api = fabric_api(cache)
    libraries = classpath_libraries(cache)
    loader = next((path for path in libraries if path.name == 'fabric-loader-0.19.5.jar'), None)
    if loader is None:
        raise SystemExit(f'Fabric Loader 0.19.5 JAR is missing from {cache}.')
    dependencies = [
        cache / CLIENT_PATH, *libraries,
        *nested_jars(api, scratch / 'fabric-api'),
        *nested_jars(loader, scratch / 'fabric-loader'),
    ]
    return os.pathsep.join(map(str, dependencies))
