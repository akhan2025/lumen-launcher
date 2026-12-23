"""Prepare a disposable git-archive source tree for profile collection only."""
from __future__ import annotations

import argparse
import hashlib
import json
import subprocess
import sys
from pathlib import Path

VERSION = "1.3.4"
MODULE = "baseline-profile"
HERE = Path(__file__).resolve().parent

# Window-aware focus is needed for the profile journey, unlike the ordinary
# single-window benchmark preflight. Keep helper classes in BenchmarkActivityKt
# so the existing app-profile filter excludes all probe-owned methods.
PROFILE_FOCUS_HELPER = r"""
private val profileFixtureTileIds = java.util.concurrent.atomic.AtomicLong()

@androidx.compose.runtime.Composable
internal fun profileFixtureFocus(label: String, focused: Boolean) {
    if (benchmarkFocusProbe == null) return
    val tile = androidx.compose.runtime.remember { profileFixtureTileIds.incrementAndGet() }
    val active = focused && androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    androidx.compose.runtime.DisposableEffect(active, label) {
        fun emit(value: Boolean) {
            android.util.Log.i("LumenProfileFocus",
                "active=$value tile=$tile at=${android.os.SystemClock.elapsedRealtimeNanos()} label=$label")
        }
        if (active) emit(true)
        onDispose { if (active) emit(false) }
    }
}
"""

def replace_once(source: str, old: str, new: str) -> str:
    if source.count(old) != 1:
        raise ValueError(f"Expected exactly one source anchor: {old!r}")
    return source.replace(old, new, 1)


def prepare(root: Path, source_sha: str, benchmark_prepare: Path) -> None:
    root = root.resolve(strict=True)
    if not root.is_dir() or any((p / ".git").exists() for p in (root, *root.parents)):
        raise ValueError("Expected a disposable archive outside any Git working checkout")
    if len(source_sha) != 40 or any(ch not in "0123456789abcdef" for ch in source_sha):
        raise ValueError("Expected exact source commit SHA")
    settings = root / "settings.gradle.kts"
    project = root / "build.gradle.kts"
    app = root / "app/build.gradle.kts"
    manifest = root / "app/src/main/AndroidManifest.xml"
    fixture = root / "app/src/main/java/app/lumen/tv/BenchmarkActivity.kt"
    marker = root / "lumen-profile-source.json"
    module = root / MODULE
    generated = root / "app/src/main/generated/baselineProfiles"
    if any(p.exists() for p in (fixture, marker, module, generated)):
        raise ValueError("Archive already contains fixture/generator/profile output")
    if (root / "app/src/main/baseline-prof.txt").exists():
        raise ValueError("Existing reviewed app profile requires explicit next-generation review")
    required = (settings, project, app, manifest, benchmark_prepare)
    if not all(p.is_file() and not p.is_symlink() for p in required):
        raise ValueError("Archive is missing a required regular source file")

    settings_text = replace_once(settings.read_text(), 'include(":app")',
                                 'include(":app")\ninclude(":baseline-profile")')
    project_text = replace_once(project.read_text(),
        'id("com.android.application") version "8.7.3" apply false',
        'id("com.android.application") version "8.7.3" apply false\n'
        '    id("com.android.test") version "8.7.3" apply false\n'
        f'    id("androidx.baselineprofile") version "{VERSION}" apply false')
    app_text = replace_once(app.read_text(), 'id("com.android.application")',
                            'id("com.android.application")\n    id("androidx.baselineprofile")')
    app_text = replace_once(app_text, 'release {\n',
                             'release {\n            signingConfig = signingConfigs.getByName("debug")\n')
    app_text = replace_once(app_text, "dependencies {\n",
                           'dependencies {\n    baselineProfile(project(":baseline-profile"))\n')
    app_text += """
baselineProfile {
    mergeIntoMain = true
    saveInSrc = true
    automaticGenerationDuringBuild = false
    // The ordinary APK already includes dependency profiles. Keep this
    // scratch experiment focused on app-owned human-readable rules.
    filter {
        include("app.lumen.tv.**")
    }
}
"""

    # Existing benchmark fixture and its focus probe, restricted to this archive.
    subprocess.run([sys.executable, str(benchmark_prepare.resolve()), str(root), "--candidate"], check=True)
    # Compose focus can survive when a platform dialog takes the window.
    # A window-aware gain/loss/disposal probe therefore verifies actual active
    # focus after BACK, rather than waiting forever for another focus callback.
    tile = root / "app/src/main/java/app/lumen/tv/ui/FocusTile.kt"
    source = replace_once(tile.read_text(),
        "                    app.lumen.tv.benchmarkFocusProbe?.invoke(label, it.isFocused)\n", "")
    source = replace_once(source, "    var focused by remember { mutableStateOf(false) }\n",
        "    var focused by remember { mutableStateOf(false) }\n"
        "    app.lumen.tv.profileFixtureFocus(label, focused)\n")
    tile.write_text(source)
    fixture.write_text(fixture.read_text() + PROFILE_FOCUS_HELPER)
    before = manifest.read_text()
    # Macrobenchmark launch intents use CATEGORY_LAUNCHER on Android 13+.
    # The original TV launch category and HOME filter remain untouched.
    before = replace_once(before,
        '<category android:name="android.intent.category.LEANBACK_LAUNCHER" />\n            </intent-filter>',
        '<category android:name="android.intent.category.LEANBACK_LAUNCHER" />\n'
        '                <category android:name="android.intent.category.LAUNCHER" />\n            </intent-filter>')
    manifest.write_text(before)
    settings.write_text(settings_text)
    project.write_text(project_text)
    app.write_text(app_text)
    module.mkdir()
    (module / "build.gradle.kts").write_text((HERE / "profile_producer.gradle.kts.template").read_text())
    src = module / "src/main/java/app/lumen/tv/profileproducer"
    src.mkdir(parents=True)
    (src / "ProfileJourneys.kt").write_text((HERE / "ProfileJourneys.kt.template").read_text())
    manifest_path = module / "src/main/AndroidManifest.xml"
    manifest_path.write_text('<manifest />\n')
    marker.write_text(json.dumps({
        "source_sha": source_sha,
        "benchmark_version": VERSION,
        "fixture_sha256": hashlib.sha256(fixture.read_bytes()).hexdigest(),
        "journey_sha256": hashlib.sha256((src / "ProfileJourneys.kt").read_bytes()).hexdigest(),
        "fixture": "synthetic-gallery-only",
    }, indent=2) + "\n")


def main() -> None:
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("archive", type=Path)
    cli.add_argument("--source-sha", required=True)
    cli.add_argument("--benchmark-prepare", type=Path, default=HERE.parent / "benchmark/prepare.py")
    args = cli.parse_args()
    prepare(args.archive, args.source_sha, args.benchmark_prepare)


if __name__ == "__main__":
    main()
