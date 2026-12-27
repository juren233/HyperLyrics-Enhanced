"""发布说明里的下载链接必须指向工作流实际上传的文件。

文件名从工作流里上传文件的那几行读出来，按 CI 的版本名、构建号代入，再换成 GitHub 上的
文件名（空格变成点），和说明里的链接逐个对照。
"""
import os
import re
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parent
WORKFLOW = SCRIPTS.parent / "workflows" / "android-release.yml"
sys.path.insert(0, str(SCRIPTS))
import module_update as mu  # noqa: E402

REPO = "juren233/HyperLyrics-Enhanced"
ENV = {**os.environ, "GITHUB_SERVER_URL": "https://github.com", "GITHUB_REPOSITORY": REPO}
LINK = re.compile(r"\]\((https://github\.com/[^)]+/releases/download/[^)]+)\)")


def uploaded_apks(step_name: str, version_name: str, version_code: str) -> set[str]:
    """工作流某一步上传的 APK，按 GitHub 上的文件名返回。"""
    text = WORKFLOW.read_text(encoding="utf-8")
    start = text.index(f"- name: {step_name}")
    end = text.find("\n      - name:", start + 1)
    step = text[start:end if end != -1 else len(text)]
    names = set()
    for raw in re.findall(r"HyperLyrics Enhanced-[^\n\"]*?\.apk", step):
        name = (raw.replace("${{ needs.gate.outputs.full_name }}", version_name)
                   .replace("${{ needs.gate.outputs.code }}", version_code)
                   .replace("${V_NAME}", version_name)
                   .replace("${V_CODE}", version_code))
        assert "$" not in name, name
        names.add(mu.github_asset_name(name))
    return names


def links(body: str) -> list[tuple[str, str]]:
    """说明里的下载链接：(标签, 文件名)。"""
    out = []
    for url in LINK.findall(body):
        tag, name = url.split("/releases/download/", 1)[1].split("/", 1)
        out.append((tag, name))
    return out


class ReleaseBodyLinksTest(unittest.TestCase):
    def test_canary_link_points_to_the_uploaded_debug_apk(self):
        body = subprocess.run(
            [str(SCRIPTS / "generate-canary-body.sh"), "8.5.0-canary.34", "250115", "a" * 40,
             f"https://github.com/{REPO}/actions/runs/1"],
            check=True, capture_output=True, text=True, env=ENV,
        ).stdout
        found = links(body)
        self.assertEqual(found, [("canary", "HyperLyrics.Enhanced-debug-v8.5.0-canary.34-250115.apk")])
        uploaded = uploaded_apks("更新 Canary 预发布 Update Rolling Canary Pre-release", "8.5.0-canary.34", "250115")
        self.assertEqual({name for _, name in found}, uploaded)
        self.assertIn("update-manifest.json", body)

    def _release_body(
        self,
        channel: str,
        version: str,
        code: str,
        *extra: str,
        commit_body: str = "- 改动",
    ) -> str:
        repo = Path(tempfile.mkdtemp())
        git = ["git", "-C", str(repo), "-c", "user.name=t", "-c", "user.email=t@example.com",
               "-c", "commit.gpgsign=false"]
        subprocess.run(["git", "init", "-q", str(repo)], check=True)
        subprocess.run([*git, "commit", "-q", "--allow-empty", "-m", "标题", "-m", commit_body], check=True)
        return subprocess.run(
            [str(SCRIPTS / "generate-release-body.sh"), "HEAD", channel, version, code, *extra],
            check=True, capture_output=True, text=True, env=ENV, cwd=repo,
        ).stdout

    def test_stable_and_beta_links_point_to_both_uploaded_apks(self):
        for channel, version, step in [
            ("stable", "8.5.0", "创建正式版发布 Create Stable Release"),
            ("beta", "8.6.0-beta.2", "创建 Beta Pre-release"),
        ]:
            with self.subTest(channel=channel):
                body = self._release_body(channel, version, "250120")
                found = links(body)
                self.assertEqual({tag for tag, _ in found}, {f"v{version}"})
                self.assertEqual({name for _, name in found}, uploaded_apks(step, version, "250120"))
                self.assertEqual(len(found), 2)
                # Release 包在前，标明日常使用。
                self.assertIn("-release-", found[0][1])
                self.assertIn("update-manifest.json", body)
                self.assertEqual("> [!WARNING]" in body, channel == "beta")

    def test_lsposed_body_keeps_links_but_drops_the_in_app_update_files(self):
        body = self._release_body("stable", "8.5.0", "250120", "lsposed")
        self.assertEqual(len(links(body)), 2)
        self.assertNotIn("update-manifest.json", body)
        self.assertIn("> [直达下载说明 / Jump to Downloads](#download-v8-5-0)", body)
        self.assertIn("## 下载说明 / Download Instructions\n<a id=\"download-v8-5-0\"></a>", body)

    def test_top_download_jump_matches_bottom_anchor_for_stable_and_beta(self):
        for channel, version, expected_anchor in [
            ("stable", "8.5.0", "download-v8-5-0"),
            ("beta", "8.6.0-beta.2", "download-v8-6-0-beta-2"),
        ]:
            with self.subTest(channel=channel, version=version):
                body = self._release_body(channel, version, "250120")
                jump = f"> [直达下载说明 / Jump to Downloads](#{expected_anchor})"
                anchor = f'## 下载说明 / Download Instructions\n<a id="{expected_anchor}"></a>'
                self.assertIn(jump, body)
                self.assertIn(anchor, body)
                self.assertNotIn("[English]", body)
                self.assertLess(body.index("标题"), body.index(jump))
                self.assertLess(body.index(jump), body.index("- 改动"))
                self.assertLess(body.index("- 改动"), body.index(anchor))

    def test_bilingual_commit_adds_english_jump_and_replaces_marker(self):
        body = self._release_body(
            "stable",
            "8.5.0",
            "250335",
            commit_body="## 新增功能：\n\n- 中文项\n\n---\n\n<!-- english -->\n\n## English Headline",
        )
        jump = "> [直达下载说明 / Jump to Downloads](#download-v8-5-0) · [English](#english-v8-5-0)"
        english_anchor = '<a id="english-v8-5-0"></a>'
        self.assertIn(jump, body)
        self.assertIn(english_anchor, body)
        self.assertNotIn("<!-- english -->", body)
        self.assertLess(body.index(jump), body.index("- 中文项"))
        self.assertLess(body.index("- 中文项"), body.index(english_anchor))
        self.assertLess(body.index(english_anchor), body.index("## English Headline"))


if __name__ == "__main__":
    unittest.main()
