"""The plain Kotlin modules run on the phone too, but Android's lint does not read them (a planted LocalDate.ofInstant in
core/model was not reported, CI run 144) and their tests run on a desktop Java. This catches the usual calls that are
newer than minSdk 29 in their main code. It is a list, not a full check: add to it when a new one turns up.
"""
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

NEWER = {
    r"\.readNBytes\(": "InputStream.readNBytes needs Android 13",
    r"\.readAllBytes\(": "InputStream.readAllBytes needs Android 13",
    r"\.transferTo\(": "InputStream.transferTo needs Android 13",
    r"\b(LocalDate|LocalTime)\.ofInstant\b": "LocalDate/LocalTime.ofInstant need Android 14",
    r"\b(List|Set|Map)\.of\(": "java's List.of/Set.of/Map.of need Android 11",
    r"\bPath\.of\(": "Path.of needs Android 14",
    r"\bFiles\.(readString|writeString)\(": "Files.readString/writeString need Android 13",
    r"\.to(Seconds|Minutes|Hours|Days|Millis|Nanos)Part\(|\.toSeconds\(\)": "Duration parts need Android 12",
    r"\bBigInteger\.TWO\b": "BigInteger.TWO needs Android 13",
    r"\bURL(En|De)coder\.(en|de)code\([^)]*Charsets": "the Charset form of URLEncoder/URLDecoder needs Android 13",
}


def jvm_modules() -> list:
    settings = (ROOT / "settings.gradle.kts").read_text(encoding="utf-8")
    found = []
    for module in re.findall(r'^include\("(:[^"]+)"\)', settings, re.MULTILINE):
        folder = ROOT / module.strip(":").replace(":", "/")
        if "libs.plugins.kotlin.jvm" in (folder / "build.gradle.kts").read_text(encoding="utf-8"):
            found.append(folder)
    return found


class JvmAndroidApiTest(unittest.TestCase):
    def test_plain_kotlin_modules_use_nothing_newer_than_the_oldest_phone(self):
        modules = jvm_modules()
        self.assertGreaterEqual(len(modules), 8, "no plain Kotlin modules found: the check would pass empty")
        found = []
        for folder in modules:
            for path in sorted((folder / "src" / "main").rglob("*.kt")):
                for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
                    if line.lstrip().startswith(("//", "*", "/*")):
                        continue
                    for pattern, why in NEWER.items():
                        if re.search(pattern, line):
                            found.append(f"{path.relative_to(ROOT)}:{number}: {why}")
        self.assertEqual([], found)


if __name__ == "__main__":
    unittest.main()
