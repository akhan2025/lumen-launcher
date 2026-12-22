"""Add an exported synthetic fixture to a disposable build directory only."""
import argparse
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument("scratch", type=Path)
parser.add_argument("--candidate", action="store_true")
args = parser.parse_args()
root = args.scratch.resolve()
# CI uses git archive into a fresh directory, never a working checkout.
if (root / ".git").exists() or not (root / "app/src/main/AndroidManifest.xml").is_file():
    raise SystemExit("Expected an archived source tree, not a Git working checkout")
source = Path(__file__).with_name("BenchmarkActivity.kt.template").read_text()
source = source.replace("// PRESET_ACTION",
    "override fun setHomePreset(preset: HomePreset) { state.value = state.value.let { it.copy(prefs = it.prefs.copy(homePreset = preset)) } }" if args.candidate else "")
source = source.replace("// PRESET_ARG",
    'homePreset = HomePreset.fromId(intent.getStringExtra("preset")),' if args.candidate else "")
(root / "app/src/main/java/app/lumen/tv/BenchmarkActivity.kt").write_text(source)
manifest = root / "app/src/main/AndroidManifest.xml"
original = manifest.read_text()
assert original.count("</application>") == 1 and ".BenchmarkActivity" not in original
manifest.write_text(original.replace("</application>", '<activity android:name=".BenchmarkActivity" android:exported="true" android:launchMode="singleTop" />\n    </application>'))
