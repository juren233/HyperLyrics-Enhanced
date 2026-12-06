import pathlib
import re
import unittest

import sync_shared_to_providers as sync

CORE_ROOT = sync.CORE_ROOT
SOURCE_ROOT = CORE_ROOT / "app/src/main/java"
CORE_PACKAGE = "com.juren233.hyperlyricsenhanced"
IMPORT = re.compile(r"^import\s+(com\.juren233\.hyperlyricsenhanced(?:\.\w+)+)", re.MULTILINE)


def expand(entries):
    """把同步范围里的目录展开成其中的 .kt 文件，只保留 Kotlin 原件。"""
    files = set()
    for entry in entries:
        path = CORE_ROOT / entry
        if entry.endswith("/"):
            files.update(path.rglob("*.kt"))
        elif path.suffix == ".kt":
            files.add(path)
    return files


def declares(file, name):
    text = file.read_text(encoding="utf-8")
    word = re.escape(name)
    type_or_property = re.compile(
        r"^[ \t]*(?:[a-z]+[ \t]+)*(?:class|object|interface|val|var|typealias)[ \t]+(?:[\w.<>?, ]+\.)?" + word + r"\b",
        re.MULTILINE,
    )
    # 函数可能带类型参数和接收者：fun <T : X<T>> List<T>.deepCopy()
    function = re.compile(r"^[ \t]*(?:[a-z]+[ \t]+)*fun\b[^\n=({]*?\b" + word + r"[ \t]*\(", re.MULTILINE)
    return type_or_property.search(text) is not None or function.search(text) is not None


def resolve(fqn):
    """找到声明被导入符号的核心源文件；导入的可能是类、顶层函数或类中的成员。"""
    parts = fqn.split(".")
    for end in range(len(parts), 3, -1):
        package_dir = SOURCE_ROOT.joinpath(*parts[: end - 1])
        name = parts[end - 1]
        if not package_dir.is_dir():
            continue
        for candidate in sorted(package_dir.glob("*.kt")):
            if declares(candidate, name):
                return candidate
    return None


class SharedSourcesImportClosureTest(unittest.TestCase):
    """副本在 HLE-Providers 里单独编译：原件引用的核心类也必须在同步范围内，否则插件编译不过。"""

    def assert_closed(self, shared, label):
        missing = []
        for file in sorted(shared):
            for fqn in IMPORT.findall(file.read_text(encoding="utf-8")):
                target = resolve(fqn)
                if target is not None and target not in shared:
                    missing.append(f"{file.relative_to(CORE_ROOT)} -> {target.relative_to(CORE_ROOT)}")
        self.assertEqual([], missing, f"{label} 的同步范围缺少被引用的核心原件")

    def test_apple_music_copies_only_reference_shared_sources(self):
        self.assert_closed(expand(sync.source_entries()), "applemusic")

    def test_other_plugins_copies_only_reference_their_shared_sources(self):
        for plugin_id in sync.PLUGIN_IDS:
            if plugin_id == "applemusic":
                continue
            entries = [sync.SHARED_API, *sync.PLUGIN_SHARED_FILES.get(plugin_id, {})]
            self.assert_closed(expand(entries), plugin_id)

    def test_policy_files_exist_in_core(self):
        lyric_dir = SOURCE_ROOT / "com/juren233/hyperlyricsenhanced/common/lyric"
        missing = [name for name in sync.POLICY_FILES if not (lyric_dir / name).is_file()]
        self.assertEqual([], missing)


if __name__ == "__main__":
    unittest.main()
