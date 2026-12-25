"""Introduce a test-only single-clip switch in a disposable source archive."""
import hashlib
import sys
from pathlib import Path

SOURCE = Path("app/src/main/java/app/lumen/tv/ui/FocusTile.kt")
TEST = Path("app/src/androidTest/java/app/lumen/tv/ui/FocusClipEvidenceTest.kt")
DECLARATION = "@Composable\ninternal fun FocusTile("
INNER = "Modifier.fillMaxSize().clip(shape)"
SWITCH = "Modifier.fillMaxSize().then(if (LocalBenchmarkInnerClip.current) Modifier.clip(shape) else Modifier)"
PIN = 'implementation("androidx.tv:tv-material:1.0.0")'


def patch_source(source: str) -> str:
    if source.count(DECLARATION) != 1 or source.count(INNER) != 1 or "LocalBenchmarkInnerClip" in source:
        raise ValueError("FocusTile shape or clip path changed; re-audit before testing")
    return source.replace(DECLARATION,
        "internal val LocalBenchmarkInnerClip = staticCompositionLocalOf { true }\n\n" + DECLARATION
    ).replace(INNER, SWITCH)


def prepare(root: Path, template: str) -> str:
    root = root.resolve()
    if (root / ".git").exists() or not (root / "app/src/main/AndroidManifest.xml").is_file():
        raise ValueError("Expected a disposable Git archive, never a working checkout")
    if PIN not in (root / "app/build.gradle.kts").read_text():
        raise ValueError("TV Material pin changed; re-audit the implementation")
    original = (root / SOURCE).read_text()
    updated = patch_source(original)
    test = root / TEST
    if test.exists():
        raise ValueError("Scratch test already exists")
    test.parent.mkdir(parents=True, exist_ok=True)
    test.write_text(template)
    (root / SOURCE).write_text(updated)
    return hashlib.sha256(original.encode()).hexdigest()


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit("usage: prepare_clip.py DISPOSABLE_ARCHIVE")
    print("FocusTile original SHA256:", prepare(Path(sys.argv[1]),
          Path(__file__).with_name("FocusClipEvidenceTest.kt.template").read_text()))
