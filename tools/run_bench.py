#!/usr/bin/env python3
"""Run paired SwiftDraw 26.3 Vulkan benchmarks in disposable Loom game directories."""

import argparse
from contextlib import contextmanager
import csv
import hashlib
import json
import math
import os
from pathlib import Path
import shutil
import signal
from statistics import median
import struct
import subprocess
import tempfile
from zipfile import BadZipFile, ZipFile

import env as local_env

ROOT = Path(__file__).resolve().parents[1]
BENCH = ROOT / "bench"
BUILD = BENCH / "build"
GAME = BUILD / "run"
GPU_ICD = Path("/usr/share/vulkan/icd.d/nvidia_icd.json")
SCENES = ("signs", "maps", "hall", "crowd")
PAIRS = (("baseline", "swiftdraw"), ("shader-control", "full-stack"))
PROFILES = {
    "baseline": (),
    "swiftdraw": ("swiftdraw",),
    "shader-control": ("sodium", "lightshade"),
    "full-stack": ("sodium", "lightshade", "swiftdraw"),
}
ARTIFACTS = {
    "fabric-api": (
        local_env.API_JAR, "0.164.0+26.3",
        "5a75198715a50a86787658617b03b97da9936d32df04896748c12135ba709de3",
    ),
    "sodium": (
        "sodium-fabric-0.9.3-beta.1+mc26.3.jar", "0.9.3-beta.1+mc26.3",
        "84cdb90d273aadbc00cddbcc82ede6e44fd33ac635f23c1d43fec28cc43b9bd6",
    ),
    "lightshade": (
        "lightshade-shader-loader-0.0.1.jar", "0.0.1",
        "3caf7826c1bd6473f7f3985ccef174779d372a350e7ef0b3fd9f810aab2ea6e8",
    ),
    "swiftdraw": (local_env.BUILD / local_env.JAR_NAME, local_env.VERSION, None),
}
METRICS = {
    "avgFps": ("avgFps",),
    "onePercentLowFps": ("onePercentLowFps",),
    "p50FrameMs": ("p50FrameMs",),
    "p95FrameMs": ("p95FrameMs",),
    "p99FrameMs": ("p99FrameMs",),
    "allocMiBPerSec": ("allocMiBPerSec",),
    "gcPauseCount": ("gc", "pauseCount"),
    "gcPauseMs": ("gc", "totalPauseMs"),
    **{f"{stage}CpuMs": ("stages", stage, "cpuMsPerFrame")
       for stage in ("extract", "submitFeatures", "guiRender", "particles")},
    **{f"{stage}WallMs": ("stages", stage, "wallMsPerFrame")
       for stage in ("extract", "submitFeatures", "guiRender", "particles")},
}
FIXTURES = {
    "signs": {"signs": 240, "scoreboardRows": 15},
    "maps": {"frames": 120, "distinctMaps": 120},
    "hall": {"chests": 160, "banners": 32, "enchantingTables": 16},
    "crowd": {"mobs": 180, "emitters": 12, "quadsPerTick": 96, "quadLifetimeTicks": 60},
}


def choices_list(value, allowed):
    names = tuple(part.strip() for part in value.split(","))
    if len(set(names)) != len(names) or any(name not in allowed for name in names):
        raise argparse.ArgumentTypeError(f"Use distinct comma-separated values from {', '.join(allowed)}")
    return names


def profile_choices(value):
    # Two baseline launches use the ordinary repetition directories.
    if tuple(part.strip() for part in value.split(",")) == ("baseline", "baseline"):
        return ("baseline", "baseline")
    return choices_list(value, PROFILES)


def arguments(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mode", choices=("visual", "perf"), default="visual")
    parser.add_argument("--scenes", type=lambda value: choices_list(value, SCENES), default=SCENES)
    parser.add_argument("--profiles", type=profile_choices, default=PAIRS[0])
    parser.add_argument("--verify-control", action="store_true",
                        help="Compare visual baseline captures from repetitions 1 and 2")
    parser.add_argument("--reps", type=int, default=2)
    parser.add_argument("--out", type=Path, help="New result directory, defaults to bench/build/results/bench-*")
    parser.add_argument("--vulkan-desktop", action="store_true", help="Use DISPLAY=:0, SDL X11 and NVIDIA Vulkan")
    parser.add_argument("--resolution", choices=("1280x720", "1920x1080"), default="1280x720")
    parser.add_argument("--warmup-sec", type=int, default=10)
    parser.add_argument("--score-sec", type=int, default=20)
    parser.add_argument("--settle-ticks", type=int, default=120)
    parser.add_argument("--timeout-sec", type=int, default=420, help="Wall-clock limit for each client process")
    parser.add_argument("--expected-device", default="RTX 2080", help="Substring of the Vulkan adapter name")
    parser.add_argument("--java-home", type=Path, help="JDK 25 installation, defaults to JAVA_HOME or local discovery")
    parser.add_argument("--gradle-home", type=Path, default=os.environ.get("GRADLE_USER_HOME") or Path.home() / ".gradle",
                        help="Offline Gradle cache, defaults to GRADLE_USER_HOME or ~/.gradle")
    for mod in ARTIFACTS:
        parser.add_argument(f"--{mod}-jar", type=Path, help=f"Override the discovered {mod} JAR")
    args = parser.parse_args(argv)
    if not 1 <= args.reps <= 100:
        parser.error("--reps must be between 1 and 100")
    if args.profiles == ("baseline", "baseline"):
        args.profiles = ("baseline",)
        args.verify_control = True
    if args.verify_control and (args.mode != "visual" or "baseline" not in args.profiles or args.reps < 2):
        parser.error("Visual control verification requires the baseline profile and at least two repetitions")
    if not 0 <= args.warmup_sec <= 180 or not 1 <= args.score_sec <= 180:
        parser.error("--warmup-sec must be 0–180 and --score-sec must be 1–180")
    if not 70 <= args.settle_ticks <= 1200 or args.timeout_sec < 1:
        parser.error("--settle-ticks must be 70–1200 and --timeout-sec must be positive")
    if not args.expected_device.strip():
        parser.error("--expected-device must contain the adapter name or a distinctive substring")
    return args


def sha256(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def discover_mod(filename):
    for folder in local_env.mod_folders(*local_env.prism_folders()):
        candidate = folder / filename
        if candidate.is_file():
            return candidate
    raise ValueError(f"{filename} is missing. Set SWIFTDRAW_MODS or supply its JAR path.")


def artifacts(args):
    needed = {"fabric-api"}
    for profile in args.profiles:
        needed.update(PROFILES[profile])
    files = {}
    for mod in sorted(needed):
        default, version, expected_hash = ARTIFACTS[mod]
        path = getattr(args, f"{mod.replace('-', '_')}_jar")
        if path is None:
            path = default if isinstance(default, Path) else discover_mod(default)
        path = path.expanduser().resolve()
        digest = sha256(path)
        if expected_hash and digest != expected_hash:
            raise ValueError(f"Unexpected SHA-256 for {path}. Expected {expected_hash}, got {digest}")
        with ZipFile(path) as archive:
            metadata = json.loads(archive.read("fabric.mod.json"))
        if metadata["id"] != mod or metadata["version"] != version:
            raise ValueError(f"Expected {mod} {version} in {path}, found {metadata['id']} {metadata['version']}")
        files[mod] = {"path": str(path), "version": version, "sha256": digest}
    return files


def observer_hash():
    digest = hashlib.sha256()
    inputs = [BENCH / name for name in ("build.gradle", "settings.gradle", "gradle.properties")]
    inputs.extend(path for path in (BENCH / "src").rglob("*") if path.is_file())
    for path in sorted(inputs):
        digest.update(path.relative_to(BENCH).as_posix().encode("utf-8") + b"\0")
        digest.update(bytes.fromhex(sha256(path)))
    return digest.hexdigest()


def environment(args):
    env = os.environ.copy()
    java = (args.java_home or local_env.jdk()).expanduser().resolve()
    gradle = args.gradle_home.expanduser().resolve()
    if not (java / "bin/java").is_file() or not (gradle / "caches").is_dir():
        raise ValueError("Expected a Java 25 installation and a populated offline Gradle cache")
    env.update(JAVA_HOME=str(java), GRADLE_USER_HOME=str(gradle))
    if args.vulkan_desktop:
        if not GPU_ICD.is_file():
            raise ValueError(f"NVIDIA Vulkan ICD is missing at {GPU_ICD}")
        env.pop("WAYLAND_DISPLAY", None)
        env.update(DISPLAY=":0", SDL_VIDEODRIVER="x11", VK_DRIVER_FILES=str(GPU_ICD))
    if not env.get("DISPLAY") and not env.get("WAYLAND_DISPLAY"):
        raise ValueError("No active desktop display. Use --vulkan-desktop for the NVIDIA X11 profile.")
    return env


@contextmanager
def exclusive_harness():
    import fcntl

    BUILD.mkdir(parents=True, exist_ok=True)
    with (BUILD / ".benchmark.lock").open("a", encoding="utf-8") as lock:
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError as failure:
            raise ValueError("Another SwiftDraw benchmark is using bench/build/run") from failure
        if GAME.exists() or GAME.is_symlink():
            raise ValueError(f"{GAME} already exists. Preserve or relocate that game directory before benchmarking.")
        yield


def stage_game(profile, files):
    mods = GAME / "mods"
    mods.mkdir()
    for mod in ("fabric-api", *PROFILES[profile]):
        entry = files[mod]
        source = Path(entry["path"])
        target = mods / source.name
        shutil.copyfile(source, target)
        if sha256(target) != entry["sha256"]:
            raise ValueError(f"{source} changed after validation")
    if "lightshade" in PROFILES[profile]:
        config = GAME / "config"
        config.mkdir()
        write_json(config / "lightshade.json",
                   {"version": 1, "enabled": True, "selectedPack": "daylight", "packs": {}})


def write_json(path, value):
    path.write_text(json.dumps(value, indent=2, ensure_ascii=False, allow_nan=False) + "\n", encoding="utf-8")


def kill_client(process):
    try:
        os.killpg(process.pid, signal.SIGTERM)
    except ProcessLookupError:
        pass
    try:
        process.wait(timeout=10)
    except subprocess.TimeoutExpired:
        os.killpg(process.pid, signal.SIGKILL)
        process.wait()


def run_client(command, env, log_path, timeout):
    with log_path.open("wb") as log:
        process = subprocess.Popen(command, cwd=BENCH, env=env, stdout=log,
                                   stderr=subprocess.STDOUT, start_new_session=True)
        try:
            return process.wait(timeout=timeout)
        except subprocess.TimeoutExpired as failure:
            kill_client(process)
            raise ValueError(f"Client exceeded {timeout} seconds. See {log_path}") from failure
        except BaseException:
            kill_client(process)
            raise


def preserve_client_logs(directory):
    log = GAME / "logs" / "latest.log"
    if log.is_file():
        shutil.copyfile(log, directory / "minecraft.log")
    crashes = GAME / "crash-reports"
    if crashes.is_dir():
        shutil.copytree(crashes, directory / "crash-reports")


def run_one(args, env, files, observer, scene, profile, rep, directory):
    directory.mkdir(parents=True)
    width, height = map(int, args.resolution.split("x"))
    properties = {
        "Mode": args.mode, "Scene": scene, "Profile": profile, "Out": directory,
        "WarmupSec": args.warmup_sec, "ScoreSec": args.score_sec, "SettleTicks": args.settle_ticks,
        "Width": width, "Height": height, "ExpectedDevice": args.expected_device,
    }
    command = ["./gradlew", "--offline", "--no-daemon", "runClient",
               *(f"-Pbench{key}={value}" for key, value in properties.items())]
    manifest = {
        "settings": {key: str(value) for key, value in properties.items()},
        "repetition": rep,
        "observerSourceSha256": observer,
        "mods": {mod: files[mod] for mod in ("fabric-api", *PROFILES[profile])},
        "gradleCommand": command,
        "environment": {key: env.get(key) for key in
                        ("JAVA_HOME", "GRADLE_USER_HOME", "DISPLAY", "WAYLAND_DISPLAY",
                         "SDL_VIDEODRIVER", "VK_DRIVER_FILES")},
    }
    write_json(directory / "manifest.json", manifest)
    if observer_hash() != observer:
        raise ValueError("Observer sources changed after the benchmark started")
    print(f"Running {args.mode} {scene} / {profile} / repetition {rep}", flush=True)
    with tempfile.TemporaryDirectory(prefix="game-", dir=BUILD) as temporary:
        GAME.symlink_to(temporary, target_is_directory=True)
        try:
            stage_game(profile, files)
            options = {
                "overrideWidth": width, "overrideHeight": height, "fullscreen": "false",
                "enableVsync": "false", "maxFps": 260, "pauseOnLostFocus": "false",
                "guiScale": 2, "lang": "en_us", "resourcePacks": "[]", "incompatibleResourcePacks": "[]",
                "onboardAccessibility": "false",
                "tutorialStep": "none", "showSubtitles": "false", "bobView": "false",
            }
            (GAME / "options.txt").write_text("".join(f"{key}:{value}\n" for key, value in options.items()),
                                              encoding="utf-8")
            log = directory / "gradle.log"
            status = run_client(command, env, log, args.timeout_sec)
            error_path = directory / "error.txt"
            if status != 0 or error_path.is_file() or not (directory / "result.json").is_file():
                detail = error_path.read_text(encoding="utf-8").strip() if error_path.is_file() else f"exit {status}"
                raise ValueError(f"Client failed ({detail}). See {log}")
        finally:
            try:
                preserve_client_logs(directory)
            finally:
                GAME.unlink()
    result = json.loads((directory / "result.json").read_text(encoding="utf-8"))
    expected = {"mode": args.mode, "scene": scene, "profile": profile, "width": width, "height": height,
                "seed": 263, "vsync": False, "fixture": FIXTURES[scene]}
    if any(result.get(key) != value for key, value in expected.items()):
        raise ValueError(f"Unexpected fixture or render settings in {directory / 'result.json'}")
    if not (directory / ("frames.csv" if args.mode == "perf" else "scene.png")).is_file():
        raise ValueError(f"Client did not write its {args.mode} artifact in {directory}")
    return result, directory


def profile_order(profiles, rep):
    scheduled = []
    for pair in PAIRS:
        members = pair if rep % 2 else reversed(pair)
        scheduled.extend(profile for profile in members if profile in profiles)
    return scheduled


def metric_at(result, keys):
    value = result["measurements"]
    for key in keys:
        if key not in value:
            return None
        value = value[key]
    if type(value) not in (int, float) or not math.isfinite(value):
        raise ValueError(f"Invalid metric {'.'.join(keys)}")
    return value


def compare_performance(control, treatment):
    rows = []
    for metric, keys in METRICS.items():
        before = metric_at(control, keys)
        after = metric_at(treatment, keys)
        delta = after - before if before is not None and after is not None else None
        rows.append({"metric": metric, "control": before, "treatment": after, "delta": delta,
                     "percentDelta": 100.0 * delta / before if delta is not None and before else None})
    return rows


def png_hash(path, image):
    digest = hashlib.sha256(struct.pack(">II", *image.size))
    digest.update(image.tobytes())
    return {"pngSha256": sha256(path), "rgbaSha256": digest.hexdigest()}


def compare_png(control, treatment, heatmap):
    from PIL import Image, ImageChops

    with Image.open(control) as before_png, Image.open(treatment) as after_png:
        before = before_png.convert("RGBA")
        after = after_png.convert("RGBA")
    result = {"controlSize": list(before.size), "treatmentSize": list(after.size),
              "controlImage": png_hash(control, before), "treatmentImage": png_hash(treatment, after)}
    if before.size != after.size:
        return {**result, "exact": False, "changedPixels": None, "maxChannelError": None, "boundingBox": None}

    red, green, blue, alpha = ImageChops.difference(before, after).split()
    error = ImageChops.lighter(ImageChops.lighter(red, green), ImageChops.lighter(blue, alpha))
    pixel_count = before.width * before.height
    changed = pixel_count - error.histogram()[0]
    bounds = error.getbbox()
    if changed:
        heatmap.parent.mkdir(parents=True, exist_ok=True)
        error.point(lambda value: min(255, value * 8)).save(heatmap)
    return {**result, "exact": changed == 0, "changedPixels": changed,
            "percentChanged": 100.0 * changed / pixel_count, "maxChannelError": error.getextrema()[1],
            "boundingBox": list(bounds) if bounds else None,
            "heatmap": str(heatmap) if changed else None}


def write_rows(path, fields, rows):
    with path.open("w", newline="", encoding="utf-8") as stream:
        writer = csv.DictWriter(stream, fields)
        writer.writeheader()
        writer.writerows(rows)


def performance_summary(root, rows):
    fields = ("scene", "pair", "repetition", "metric", "control", "treatment", "delta", "percentDelta")
    write_rows(root / "paired.csv", fields, rows)
    groups = {}
    for row in rows:
        key = (row["scene"], row["pair"], row["metric"])
        groups.setdefault(key, []).append(row)
    summaries = []
    for (scene, pair, metric), group in groups.items():
        absolute = [row["delta"] for row in group if row["delta"] is not None]
        relative = [row["percentDelta"] for row in group if row["percentDelta"] is not None]
        summaries.append({"scene": scene, "pair": pair, "metric": metric, "pairs": len(group),
                          "medianDelta": median(absolute) if absolute else None,
                          "medianPercentDelta": median(relative) if relative else None})
    fields = ("scene", "pair", "metric", "pairs", "medianDelta", "medianPercentDelta")
    write_rows(root / "summary.csv", fields, summaries)
    return summaries


def check_pair_settings(control_result, treatment_result, scene, checkpoint):
    compare_settings = ("device", "fixture", "width", "height", "vsync", "presentMode", "gameFramerateLimit",
                        "renderDistance", "simulationDistance", "guiScale", "fov", "cameraPeriodSec", "shaderPack")
    if any(control_result.get(k) != treatment_result.get(k) for k in compare_settings):
        raise ValueError(f"Paired run settings diverged for {scene} {checkpoint}")


def compare_visual_pair(root, shared, control_dir, treatment_dir):
    scene = shared["scene"]
    captures = ["scene.png", "decorations.png"] if scene == "maps" else ["scene.png"]
    for name in captures:
        heatmap = root / "diffs" / scene / f"rep-{shared['repetition']:02d}" / shared["pair"] / name
        yield {**shared, "capture": name,
               "controlPath": str(control_dir / name), "treatmentPath": str(treatment_dir / name),
               **compare_png(control_dir / name, treatment_dir / name, heatmap)}


def compare_runs(args, root, runs):
    rows = []
    paired_profiles = set()
    for scene in args.scenes:
        for rep in range(1, args.reps + 1):
            for baseline, candidate in PAIRS:
                control = runs.get((scene, rep, baseline))
                treatment = runs.get((scene, rep, candidate))
                if control is None or treatment is None:
                    continue
                control_result, control_dir = control
                treatment_result, treatment_dir = treatment
                check_pair_settings(control_result, treatment_result, scene, f"repetition {rep}")
                paired_profiles.update((baseline, candidate))
                pair = f"{baseline}_vs_{candidate}"
                shared = {"scene": scene, "pair": pair, "repetition": rep}
                if args.mode == "perf":
                    rows.extend({**shared, **row} for row in compare_performance(control_result, treatment_result))
                else:
                    rows.extend(compare_visual_pair(root, shared, control_dir, treatment_dir))
    controls = []
    if args.verify_control:
        paired_profiles.add("baseline")
        for scene in args.scenes:
            first_result, first_dir = runs[scene, 1, "baseline"]
            second_result, second_dir = runs[scene, 2, "baseline"]
            check_pair_settings(first_result, second_result, scene, "control repetitions 1 and 2")
            shared = {"scene": scene, "pair": "baseline_vs_baseline", "repetition": 1, "treatmentRepetition": 2}
            controls.extend(compare_visual_pair(root, shared, first_dir, second_dir))
    rows.extend(controls)
    summary = performance_summary(root, rows) if args.mode == "perf" else []
    report = {"mode": args.mode, "comparisons": rows, "summary": summary}
    if args.mode == "visual":
        report["controlExact"] = all(row["exact"] for row in controls) if controls else None
        report["unpairedProfiles"] = sorted(set(args.profiles) - paired_profiles)
    write_json(root / "comparisons.json", report)
    return report


def main():
    args = arguments()
    if args.mode == "visual":
        try:
            import PIL  # noqa: F401  # Check the comparison dependency before launching a client.
        except ImportError as failure:
            raise ValueError("Pillow is required for visual comparisons") from failure
    env = environment(args)
    files = artifacts(args)
    observer = observer_hash()
    with exclusive_harness():
        if args.out:
            root = args.out.expanduser().resolve()
            if root.is_relative_to(GAME):
                raise ValueError("Results must be outside the disposable game directory")
            root.mkdir(parents=True)
        else:
            results_base = BUILD / "results"
            results_base.mkdir(exist_ok=True)
            root = Path(tempfile.mkdtemp(prefix=f"{args.mode}-", dir=results_base))
        runs = {}
        for rep in range(1, args.reps + 1):
            for scene in args.scenes:
                for profile in profile_order(args.profiles, rep):
                    directory = root / scene / f"rep-{rep:02d}" / profile
                    runs[scene, rep, profile] = run_one(args, env, files, observer, scene, profile, rep, directory)
        report = compare_runs(args, root, runs)
    print(f"Benchmark results in {root}")
    if args.mode == "visual":
        rows = report["comparisons"]
        if report["unpairedProfiles"]:
            print(f"Unpaired visual profiles: {', '.join(report['unpairedProfiles'])}")
        if not rows:
            raise ValueError("Visual benchmark produced zero comparisons")
        differences = sum(not item["exact"] for item in rows)
        print(f"{len(rows)} paired captures, {differences} with pixel differences")
        if differences:
            return 2
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, ValueError, KeyError, BadZipFile) as error:
        raise SystemExit(f"Benchmark failed: {error}") from error
