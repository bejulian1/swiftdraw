#!/usr/bin/env python3
"""Run the offline Java tests and validate the packaged SwiftDraw release."""

import argparse
import json
import os
from pathlib import Path
import re
import subprocess
from tempfile import TemporaryDirectory
from unittest.mock import patch
from zipfile import ZipFile

import env
import run_bench

LANGUAGES = ('en_us', 'nb_no', 'no_no')
REQUIRED_TESTS = {'CoreTests', 'TextAndMapTests', 'FeatureAndParticleTests', 'MapTests'}
RESOURCES = env.ROOT / 'src/main/resources'
MAIN_SOURCES = env.ROOT / 'src/main/java'
TEST_SOURCES = env.ROOT / 'src/test/java'
LANG_PATH = Path('assets/swiftdraw/lang')
REQUIRED_MIXINS = {
    'MinecraftLifecycleMixin', 'GuiHudMixin', 'GuiRenderStateMixin', 'GuiTextGlyphMixin', 'GuiTextRenderStateMixin',
    'TextFeatureRendererMixin', 'FontProviderInvalidationMixin', 'AbstractSignRendererMixin', 'SubmitNodeCollectionMixin',
    'MapPacketMixin', 'MapRendererMixin', 'RenderTypeFeatureGroupMixin', 'QuadParticleRenderStateMixin',
    'SignFontGlyphMixin', 'GuiNodeBoundsMixin', 'MapTextureResetMixin', 'MapTextureUploadMixin',
    'MapDecorationDataMixin', 'MapDecorationAtlasMixin', 'ItemFrameRendererMixin',
}
# Keep the checked spellings split so this check can scan its own source.
BANNED = re.compile(rb'cod' rb'ex|ast' rb'ra|lys' rb'vev', re.IGNORECASE)


def run_java_tests(jar_path):
    with ZipFile(jar_path) as jar:
        icon_path = json.loads(jar.read('fabric.mod.json'))['icon']
    sources = sorted(TEST_SOURCES.rglob('*.java'))
    tests = [source for source in sources if source.name.endswith('Tests.java')]
    if missing := REQUIRED_TESTS - {source.stem for source in tests}:
        raise SystemExit(f'Missing Java test entry points: {sorted(missing)}')
    java = env.jdk() / 'bin'
    with TemporaryDirectory(dir=env.BUILD) as temporary:
        scratch = Path(temporary)
        compiled = scratch / 'tests'
        compiled.mkdir()
        dependencies = env.classpath(scratch)
        classpath = os.pathsep.join((str(jar_path), dependencies))
        subprocess.run([
            str(java / 'javac'), *env.JAVAC_FLAGS, '-classpath', classpath,
            '-d', str(compiled), *map(str, sources),
        ], check=True)

        runtime = os.pathsep.join((str(compiled), classpath))
        for source in tests:
            contents = source.read_text(encoding='utf-8')
            package = re.search(r'^\s*package\s+([\w.]+)\s*;', contents, re.MULTILINE)
            main_class = f'{package[1]}.{source.stem}' if package else source.stem
            args = [str(jar_path), icon_path] if source.stem == 'CoreTests' else []
            launcher = str(java / 'java')
            subprocess.run([launcher, '-cp', runtime, main_class, *args], cwd=scratch, check=True)
            if source.stem == 'MapTests':
                # Use a separate headless JVM for the transforming class loader.
                mods = os.pathsep.join((str(jar_path), str(env.fabric_api(env.prism_cache()).resolve())))
                subprocess.run([launcher, '-Djava.awt.headless=true', f'-Dfabric.addMods={mods}',
                                '-cp', runtime, main_class, str(compiled)], cwd=scratch, check=True)
            print(f'Passed {main_class}', flush=True)


def check_translations():
    errors = []
    english = json.loads((RESOURCES / LANG_PATH / 'en_us.json').read_text(encoding='utf-8'))
    for name in LANGUAGES:
        table = json.loads((RESOURCES / LANG_PATH / f'{name}.json').read_text(encoding='utf-8'))
        if diff := sorted(set(table) ^ set(english)):
            errors.append(f'{name}: translation keys differ from en_us: {diff}')
        if invalid := sorted(key for key, value in table.items() if not isinstance(value, str) or not value.strip()):
            errors.append(f'{name}: empty or invalid translation values: {invalid}')
        for key in set(english) & set(table):
            if isinstance(table[key], str) and isinstance(english[key], str):
                placeholders = r'%(?:\d+\$)?s'
                if len(re.findall(placeholders, table[key])) != len(re.findall(placeholders, english[key])):
                    errors.append(f'{name}: placeholder count differs for {key}')

    used = set()
    for source in MAIN_SOURCES.rglob('*.java'):
        contents = source.read_text(encoding='utf-8')
        used.update(re.findall(r'"(swiftdraw\.(?:command|hud)\.[a-z_.]+)"', contents))
    if missing := sorted(used - set(english)):
        errors.append(f'Missing translation keys: {missing}')
    return errors


def check_icon_path(jar, icon):
    if not isinstance(icon, str) or not icon.lower().endswith('.png'):
        raise ValueError('fabric.mod.json must declare a PNG icon path')
    try:
        with jar.open(icon) as image:
            if image.read(8) != b'\x89PNG\r\n\x1a\n':
                raise ValueError(f'The declared JAR icon {icon} has an invalid PNG signature')
    except KeyError as error:
        raise ValueError(f'The declared JAR icon {icon} is missing') from error


def check_archive(jar_path):
    errors = []
    with ZipFile(jar_path) as jar:
        names = set(jar.namelist())
        for path in ('fabric.mod.json', 'swiftdraw.mixins.json', 'LICENSE',
                     *((LANG_PATH / f'{name}.json').as_posix() for name in LANGUAGES)):
            source = env.ROOT / 'LICENSE' if path == 'LICENSE' else RESOURCES / path
            if path not in names:
                errors.append(f'{path} is missing from the JAR')
            elif jar.read(path) != source.read_bytes():
                errors.append(f'{path} in the JAR differs from the source')
        if 'fabric.mod.json' in names:
            mod = json.loads(jar.read('fabric.mod.json'))
            try:
                check_icon_path(jar, mod.get('icon'))
            except ValueError as error:
                errors.append(str(error))
        if {'fabric.mod.json', 'swiftdraw.mixins.json'} <= names:
            mixins = json.loads(jar.read('swiftdraw.mixins.json'))
            expected_mod = {
                'id': 'swiftdraw', 'version': env.VERSION, 'name': 'SwiftDraw',
                'environment': 'client', 'license': 'MIT', 'authors': ['Julian'],
                'mixins': ['swiftdraw.mixins.json'],
                'depends': {'minecraft': '=26.3', 'fabricloader': '>=0.19.5',
                            'java': '>=25', 'fabric-api': '>=0.164.0'},
            }
            for field, expected in expected_mod.items():
                if mod.get(field) != expected:
                    errors.append(f'Unexpected fabric.mod.json field {field}')
            if (mixins.get('package') != 'no.julian.swiftdraw.mixin'
                    or mixins.get('plugin') != 'no.julian.swiftdraw.config.SwiftDrawMixinPlugin'
                    or mixins.get('compatibilityLevel') != 'JAVA_25'
                    or mixins.get('injectors', {}).get('defaultRequire') != 1
                    or mixins.get('required') is not True):
                errors.append('Invalid mixin plugin, package, compatibility level or injector requirement')

            entrypoints = mod.get('entrypoints', {}).get('client', [])
            if entrypoints != ['no.julian.swiftdraw.SwiftDrawClient']:
                errors.append('Unexpected SwiftDraw client entrypoint')
            listing = mixins.get('client', [])
            if missing := sorted(REQUIRED_MIXINS - set(listing)):
                errors.append(f'Missing client mixin declarations: {missing}')
            if len(set(listing)) != len(listing):
                errors.append('Client mixin declarations contain duplicates')
            classes = [*entrypoints, mixins['plugin'], *(f'{mixins["package"]}.{name}' for name in listing)]
            for name in classes:
                if name.replace('.', '/') + '.class' not in names:
                    errors.append(f'Missing class from the JAR: {name}')

        for name in sorted(names):
            if BANNED.search(name.encode('utf-8')) or BANNED.search(jar.read(name)):
                errors.append(f'Stale name in JAR entry {name}')
    return errors


def check_source_names():
    errors = []
    tools = [env.ROOT / 'tools' / name for name in ('env.py', 'build.py', 'test.py', 'deliver.py', 'run_bench.py')]
    docs = [env.ROOT / name for name in ('README.md', 'CHANGELOG.md', 'CONTRIBUTING.md', 'CODE_OF_CONDUCT.md',
                                        'SECURITY.md', 'bench/README.md')]
    for path in sorted([*(env.ROOT / 'src').rglob('*'), *tools, *docs]):
        if not path.is_file() or '__pycache__' in path.parts:
            continue
        name = path.relative_to(env.ROOT).as_posix()
        if BANNED.search(name.encode('utf-8')) or BANNED.search(path.read_bytes()):
            errors.append(f'Stale name in {name}')
    return errors


def test_benchmark_discovery():
    with TemporaryDirectory() as temporary, patch.dict(os.environ):
        fixture = Path(temporary)
        prism = fixture / 'prism'
        for name, layout, filename in (
            ('Fabric 26.3', 'minecraft', env.API_JAR),
            ('Shader instance', '.minecraft', run_bench.ARTIFACTS['sodium'][0]),
        ):
            folder = prism / 'instances' / name / layout / 'mods'
            folder.mkdir(parents=True)
            (folder / filename).touch()
        os.environ['SWIFTDRAW_PRISM_CACHE'] = str(prism)
        os.environ.pop('SWIFTDRAW_MODS', None)
        with patch.object(env, 'ROOT', fixture):
            assert run_bench.discover_mod(env.API_JAR).parent.name == 'mods', 'Fabric API discovery failed'
            assert run_bench.discover_mod(run_bench.ARTIFACTS['sodium'][0]).parent.parent.name == '.minecraft', (
                'Prism discovery skipped the .minecraft layout')
        mods = fixture / 'custom mods'
        mods.mkdir()
        (mods / env.API_JAR).touch()
        os.environ['SWIFTDRAW_MODS'] = str(mods)
        assert run_bench.discover_mod(env.API_JAR) == mods / env.API_JAR, 'SWIFTDRAW_MODS must take precedence'

        java = fixture / 'jdk'
        (java / 'bin').mkdir(parents=True)
        for executable in ('java', 'javac'):
            (java / 'bin' / executable).touch()
        gradle = fixture / 'gradle'
        (gradle / 'caches').mkdir(parents=True)
        os.environ.update(JAVA_HOME=str(java), GRADLE_USER_HOME=str(gradle), DISPLAY=':0')
        launch_env = run_bench.environment(run_bench.arguments([]))
        assert launch_env['JAVA_HOME'] == str(java.resolve()), 'Benchmark must respect JAVA_HOME'
        assert launch_env['GRADLE_USER_HOME'] == str(gradle.resolve()), 'Benchmark must respect GRADLE_USER_HOME'
        del os.environ['GRADLE_USER_HOME']
        assert run_bench.arguments([]).gradle_home == Path.home() / '.gradle', 'Expected the standard Gradle home'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jar', type=Path, default=env.BUILD / env.JAR_NAME, help='built JAR to validate')
    jar_path = parser.parse_args().jar.resolve()
    if not jar_path.is_file():
        raise SystemExit(f'{jar_path.name} is missing. Run tools/build.py first.')

    errors = [*check_translations(), *check_archive(jar_path), *check_source_names()]
    if errors:
        raise SystemExit('\n'.join(errors))
    test_benchmark_discovery()
    run_java_tests(jar_path)
    print('Release metadata, JAR PNG icon, translations, naming and benchmark discovery checks passed.')


if __name__ == '__main__':
    try:
        main()
    except subprocess.CalledProcessError as error:
        raise SystemExit(error.returncode) from error
