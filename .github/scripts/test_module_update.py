"""module_update.py 的自检，同时生成 app 单元测试用的小补丁样本。

    python3 .github/scripts/test_module_update.py            # 跑自检
    python3 .github/scripts/test_module_update.py --fixtures app/src/test/resources/module-update
"""
import json
import lzma
import random
import struct
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import module_update as mu  # noqa: E402


def _blob(seed: int, size: int) -> bytes:
    rng = random.Random(seed)
    words = [bytes(rng.randrange(256) for _ in range(rng.randrange(4, 24))) for _ in range(200)]
    out = bytearray()
    while len(out) < size:
        out += rng.choice(words)
    return bytes(out[:size])


def make_full_apk(path: Path, version: int) -> None:
    """一个结构上像完整包的小 zip：dex 压缩、带内置插件、带 v1 签名文件。"""
    dex = bytearray(_blob(1, 20_000))
    for i in range(version * 7):  # 新版本改动少量字节，模拟代码变更
        dex[(i * 997) % len(dex)] ^= 0x5A
    dex2 = _blob(2 + version, 4_000)
    with zipfile.ZipFile(path, "w") as archive:
        def put(name, data, method):
            info = zipfile.ZipInfo(name, date_time=(1981, 1, 1, 1, 1, 2))
            info.compress_type = method
            archive.writestr(info, data)
        put("AndroidManifest.xml", b"<manifest versionCode=%d/>" % version, zipfile.ZIP_DEFLATED)
        put("classes.dex", bytes(dex), zipfile.ZIP_DEFLATED)
        put("classes2.dex", dex2, zipfile.ZIP_DEFLATED)
        put("resources.arsc", _blob(9, 4_000), zipfile.ZIP_STORED)
        put(mu.PLUGIN_ASSET, _blob(10 + version, 3_000), zipfile.ZIP_STORED)
        put("META-INF/MANIFEST.MF", b"Manifest-Version: 1.0\n", zipfile.ZIP_DEFLATED)
        put("META-INF/CERT.SF", b"sig", zipfile.ZIP_DEFLATED)
        put("META-INF/CERT.RSA", b"rsa", zipfile.ZIP_DEFLATED)


class ModuleUpdateTest(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp())
        self.full1 = self.tmp / "full1.apk"
        self.full2 = self.tmp / "full2.apk"
        make_full_apk(self.full1, 1)
        make_full_apk(self.full2, 2)
        self.slim1 = self.tmp / "slim1.apk"
        self.slim2 = self.tmp / "slim2.apk"
        mu.make_slim(self.full1, self.slim1)
        mu.make_slim(self.full2, self.slim2)

    def test_slim_drops_plugin_and_v1_signature_and_stores_dex(self):
        with zipfile.ZipFile(self.slim2) as archive:
            names = archive.namelist()
            self.assertNotIn(mu.PLUGIN_ASSET, names)
            self.assertFalse([n for n in names if n.startswith("META-INF/")])
            for dex in ("classes.dex", "classes2.dex"):
                self.assertEqual(archive.getinfo(dex).compress_type, zipfile.ZIP_STORED)
            self.assertIsNone(archive.testzip())
        with zipfile.ZipFile(self.full2) as full, zipfile.ZipFile(self.slim2) as slim:
            self.assertEqual(full.read("classes.dex"), slim.read("classes.dex"))

    def test_patch_base_appends_compressed_dex_in_name_order(self):
        base = mu.patch_base(self.full1)
        with zipfile.ZipFile(self.full1) as archive:
            tail = archive.read("classes.dex") + archive.read("classes2.dex")
        self.assertEqual(base, self.full1.read_bytes() + tail)
        self.assertEqual(mu.patch_base(self.slim1), self.slim1.read_bytes())

    def test_patch_round_trip_from_full_and_slim(self):
        target = self.slim2.read_bytes()
        for base_apk in (self.full1, self.slim1):
            patch = mu.make_patch(mu.patch_base(base_apk), target)
            self.assertEqual(patch[:8], mu.PATCH_MAGIC)
            self.assertEqual(mu.apply_patch(mu.patch_base(base_apk), patch), target)

    def test_patch_blocks_decode_within_the_phone_memory_limit(self):
        # 比字典上限大的数据：字典封顶，解码仍在手机端的内存上限内。
        big = _blob(42, mu.MAX_DICT_SIZE + (2 << 20))
        self.assertEqual(mu._unxz(mu._xz(big)), big)
        # 小数据的字典不比数据大：解码只要很少内存。
        small = _blob(43, 50_000)
        decoder = lzma.LZMADecompressor(format=lzma.FORMAT_XZ, memlimit=1 << 20)
        self.assertEqual(decoder.decompress(mu._xz(small)), small)

    def test_patch_with_oversized_dictionary_is_rejected(self):
        target = self.slim2.read_bytes()
        patch = with_default_xz_dictionary(mu.make_patch(mu.patch_base(self.slim1), target))
        with self.assertRaises(lzma.LZMAError):
            mu.apply_patch(mu.patch_base(self.slim1), patch)

    def test_manifest_lists_only_lower_versions_once(self):
        config = {
            "channel": "beta", "tag": "v2", "versionName": "2", "versionCode": 2,
            "variants": {"release": {
                "fullApk": str(self.full2), "slimApk": str(self.slim2),
                "bases": [{"versionCode": 1, "apk": str(self.full1)},
                          {"versionCode": 1, "apk": str(self.slim1)},
                          {"versionCode": 1, "apk": str(self.full1)},
                          {"versionCode": 3, "apk": str(self.slim1)}],
            }},
        }
        cfg = self.tmp / "cfg.json"
        cfg.write_text(json.dumps(config))
        out = self.tmp / "out"
        self.assertEqual(mu.main(["manifest", "--config", str(cfg), "--out-dir", str(out)]), 0)
        doc = json.loads((out / "update-manifest.json").read_text())
        patches = doc["variants"]["release"]["patches"]
        self.assertEqual(len(patches), 2)
        self.assertEqual({p["baseApkSha256"] for p in patches},
                         {mu.sha256_file(self.full1), mu.sha256_file(self.slim1)})
        for p in patches:
            self.assertEqual(mu.sha256_file(out / p["file"]), p["sha256"])
        self.assertEqual(doc["variants"]["release"]["slim"]["sha256"], mu.sha256_file(self.slim2))

    def test_parallel_patches_match_serial_byte_for_byte(self):
        full3, slim3 = self.tmp / "full3.apk", self.tmp / "slim3.apk"
        make_full_apk(full3, 3)
        mu.make_slim(full3, slim3)
        bases = [{"versionCode": 1, "apk": str(self.full1)}, {"versionCode": 1, "apk": str(self.slim1)},
                 {"versionCode": 2, "apk": str(self.full2)}, {"versionCode": 2, "apk": str(self.slim2)}]
        spec = {"fullApk": str(full3), "slimApk": str(slim3), "bases": bases}
        specs = {"release": spec, "debug": dict(spec, bases=bases[::-1])}
        results = {}
        for workers in (1, 4):
            out = self.tmp / f"out-{workers}"
            out.mkdir()
            entries = mu.build_variants(specs, out, 3, workers=workers)
            results[workers] = (json.dumps(entries, indent=2), {f.name: f.read_bytes() for f in out.iterdir()})
        self.assertEqual(results[4], results[1])

        # 每条记录指向自己那份补丁：构建号从新到旧，补丁能把对应底包还原成目标。
        entries, files = json.loads(results[4][0]), results[4][1]
        self.assertEqual(list(entries), ["release", "debug"])
        self.assertEqual(len(files), 8)
        by_sha = {mu.sha256_file(Path(b["apk"])): Path(b["apk"]) for b in bases}
        for entry in entries.values():
            self.assertEqual([p["fromVersionCode"] for p in entry["patches"]], [2, 2, 1, 1])
            for p in entry["patches"]:
                self.assertEqual(list(p), ["fromVersionCode", "baseApkSha256", "file", "size", "sha256"])
                patch = files[p["file"]]
                self.assertEqual((len(patch), mu.sha256_bytes(patch)), (p["size"], p["sha256"]))
                self.assertEqual(mu.apply_patch(mu.patch_base(by_sha[p["baseApkSha256"]]), patch),
                                 slim3.read_bytes())

    def test_a_failed_parallel_patch_fails_the_whole_run(self):
        broken = self.tmp / "broken.apk"
        broken.write_bytes(b"not a zip")
        specs = {"release": {"fullApk": str(self.full2), "slimApk": str(self.slim2), "bases": [
            {"versionCode": 1, "apk": str(self.full1)}, {"versionCode": 1, "apk": str(broken)}]}}
        out = self.tmp / "out"
        out.mkdir()
        with self.assertRaises(zipfile.BadZipFile):
            mu.build_variants(specs, out, 2, workers=2)

    def test_github_asset_name(self):
        self.assertEqual(mu.github_asset_name("HyperLyrics Enhanced v1.apk"), "HyperLyrics.Enhanced.v1.apk")


class PrepareUpdateAssetsTest(unittest.TestCase):
    """CI 侧：旧 Canary 的 artifact 过期或取不到时只跳过它，构建照常出 manifest。"""

    def setUp(self):
        import os
        import prepare_update_assets as pua
        self.pua = pua
        self.tmp = Path(tempfile.mkdtemp())
        os.environ["GITHUB_REPOSITORY"] = "owner/repo"
        self.old = {}
        for code in (101, 102, 103, 104):
            apk = self.tmp / f"src-{code}.apk"
            make_full_apk(apk, code - 100)
            self.old[code] = apk

    def fake_gh(self, artifacts, broken=()):
        calls = []

        def gh(*args):
            calls.append(args)
            if args[0] == "api":
                return json.dumps({"artifacts": artifacts})
            if args[0] == "run" and args[1] == "download":
                name = args[args.index("--name") + 1]
                if name in broken:
                    raise self.pua.subprocess.CalledProcessError(1, "gh run download")
                code = int(name.rsplit("-", 1)[1])
                target = Path(args[args.index("--dir") + 1])
                (target / f"HyperLyrics Enhanced-debug-v8.5.0-canary.{code}-{code}.apk").write_bytes(self.old[code].read_bytes())
                return ""
            raise AssertionError(args)
        return gh, calls

    @staticmethod
    def artifact(code, run_id, created, expired=False, n=None):
        return {"name": f"canary-debug-v8.5.0-canary.{n or code}-{code}", "expired": expired,
                "created_at": created, "workflow_run": {"id": run_id}}

    def test_expired_and_unreachable_artifacts_are_skipped(self):
        artifacts = [
            self.artifact(104, 4, "2026-12-01T04:00:00Z", expired=True),
            self.artifact(103, 3, "2026-12-01T03:00:00Z"),
            self.artifact(102, 2, "2026-12-01T02:00:00Z"),
            self.artifact(101, 1, "2026-12-01T01:00:00Z"),
            self.artifact(105, 5, "2026-12-01T05:00:00Z"),  # 不低于本次构建号
        ]
        gh, calls = self.fake_gh(artifacts, broken={"canary-debug-v8.5.0-canary.103-103"})
        bases = self.pua.canary_artifact_bases(105, self.tmp / "work", gh=gh)
        self.assertEqual([b["versionCode"] for b in bases], [102, 101])
        downloaded = [c[c.index("--name") + 1] for c in calls if c[0] == "run"]
        self.assertNotIn("canary-debug-v8.5.0-canary.104-104", downloaded)
        self.assertNotIn("canary-debug-v8.5.0-canary.105-105", downloaded)

    def test_same_build_number_uses_the_newest_artifact_only(self):
        artifacts = [
            self.artifact(102, 7, "2026-12-01T07:00:00Z", n=27),
            self.artifact(102, 6, "2026-12-01T06:00:00Z", n=26),
        ]
        gh, calls = self.fake_gh(artifacts)
        bases = self.pua.canary_artifact_bases(110, self.tmp / "work", gh=gh)
        self.assertEqual(len(bases), 1)
        run_ids = [c[2] for c in calls if c[0] == "run"]
        self.assertEqual(run_ids, ["7"])

    def test_pull_request_artifacts_are_never_used_as_bases(self):
        newest_pr = dict(self.artifact(102, 9, "2026-12-01T09:00:00Z"),
                         name="pr86-canary-debug-v8.5.0-canary.47-102")
        artifacts = [newest_pr, self.artifact(102, 7, "2026-12-01T07:00:00Z")]
        gh, calls = self.fake_gh(artifacts)
        bases = self.pua.canary_artifact_bases(110, self.tmp / "work", gh=gh)
        self.assertEqual([b["versionCode"] for b in bases], [102])
        run_ids = [c[2] for c in calls if c[0] == "run"]
        self.assertEqual(run_ids, ["7"])

    def test_manifest_still_written_when_every_old_artifact_is_gone(self):
        gh, _ = self.fake_gh([self.artifact(101, 1, "2026-11-01T00:00:00Z", expired=True)])
        self.assertEqual(self.pua.canary_artifact_bases(105, self.tmp / "work", gh=gh), [])
        full = self.tmp / "new.apk"
        make_full_apk(full, 9)
        original_sign = self.pua.sign_slim
        original_bases = self.pua.canary_artifact_bases
        self.pua.sign_slim = lambda src, out, work: (mu.make_slim(src, out), out)[1]
        self.pua.canary_artifact_bases = lambda code, work: []
        try:
            out = self.tmp / "out"
            rc = self.pua.main(["--channel", "canary", "--tag", "canary", "--version-name", "8.5.0-canary.9",
                                "--version-code", "105", "--variant", f"debug={full}",
                                "--bases-from-canary-artifacts", "--out-dir", str(out)])
        finally:
            self.pua.sign_slim = original_sign
            self.pua.canary_artifact_bases = original_bases
        self.assertEqual(rc, 0)
        doc = json.loads((out / "update-manifest.json").read_text())
        self.assertEqual(doc["variants"]["debug"]["patches"], [])
        self.assertEqual(doc["variants"]["debug"]["full"]["sha256"], mu.sha256_file(full))


    def test_release_bases_keep_the_last_stable_and_skip_failed_downloads(self):
        def rel(tag, code, prerelease):
            return {"tag_name": tag, "prerelease": prerelease, "draft": False, "assets": [
                {"name": f"HyperLyrics.Enhanced-release-v{tag[1:]}-{code}.apk"},
                {"name": f"HyperLyrics.Enhanced-debug-v{tag[1:]}-{code}.apk"}]}
        releases = [
            {"tag_name": "canary", "prerelease": True, "draft": False,
             "assets": [{"name": "HyperLyrics.Enhanced-debug-v8.6.0-canary.3-120.apk"}]},
            rel("v8.6.0-beta.4", 115, True), rel("v8.6.0-beta.3", 114, True),
            rel("v8.6.0-beta.2", 113, True), rel("v8.6.0-beta.1", 112, True),
            rel("v8.5.0", 110, False), rel("v8.4.0", 100, False),
        ]
        downloaded = []

        def gh(*args):
            if args[0] == "api":
                return json.dumps(releases)
            if args[:2] == ("release", "download"):
                name = args[args.index("--pattern") + 1]
                if "beta.3" in name and "release" in name:
                    raise self.pua.subprocess.CalledProcessError(1, "gh release download")
                downloaded.append(name)
                target = Path(args[args.index("--dir") + 1])
                (target / name).write_bytes(b"apk")
                return ""
            raise AssertionError(args)

        bases = self.pua.release_bases(116, self.tmp / "work", gh=gh)
        # 最近 3 个（115、114、113）再加最近的正式版 110；114 的 release 包下载失败，跳过。
        self.assertEqual([b["versionCode"] for b in bases["release"]], [115, 113, 110])
        self.assertEqual([b["versionCode"] for b in bases["debug"]], [115, 114, 113, 110])
        self.assertFalse(any("canary" in name or "8.4.0" in name for name in downloaded))

def with_default_xz_dictionary(patch: bytes) -> bytes:
    """同一补丁，三段改用 xz 默认的 64 MiB 字典重新压缩：用来检查超限字典会被拒收。"""
    control_len, diff_len, new_len = struct.unpack("<qqq", patch[8:32])
    body = patch[32:]
    blocks = [lzma.decompress(body[:control_len]), lzma.decompress(body[control_len:control_len + diff_len]),
              lzma.decompress(body[control_len + diff_len:])]
    packed = [lzma.compress(b, format=lzma.FORMAT_XZ, check=lzma.CHECK_CRC64,
                            preset=9 | lzma.PRESET_EXTREME) for b in blocks]
    return (mu.PATCH_MAGIC + struct.pack("<qqq", len(packed[0]), len(packed[1]), new_len)
            + b"".join(packed))


def write_fixtures(out_dir: Path) -> None:
    out_dir.mkdir(parents=True, exist_ok=True)
    full1, full2 = out_dir / "full-v1.apk", out_dir / "full-v2.apk"
    make_full_apk(full1, 1)
    make_full_apk(full2, 2)
    slim1, slim2 = out_dir / "slim-v1.apk", out_dir / "slim-v2.apk"
    mu.make_slim(full1, slim1)
    mu.make_slim(full2, slim2)
    target = slim2.read_bytes()
    (out_dir / "full-v1-to-slim-v2.hlepatch").write_bytes(mu.make_patch(mu.patch_base(full1), target))
    (out_dir / "slim-v1-to-slim-v2.hlepatch").write_bytes(mu.make_patch(mu.patch_base(slim1), target))
    (out_dir / "slim-v1-to-slim-v2-64m-dict.hlepatch").write_bytes(
        with_default_xz_dictionary((out_dir / "slim-v1-to-slim-v2.hlepatch").read_bytes()))
    full2.unlink()
    print("fixtures written to", out_dir)


if __name__ == "__main__":
    if len(sys.argv) == 3 and sys.argv[1] == "--fixtures":
        write_fixtures(Path(sys.argv[2]))
    else:
        unittest.main()
