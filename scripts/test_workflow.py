"""离线验证。临时目录和假包，不使用真实签名、设备或网络。"""
import argparse
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import workflow as flow

REAL_INSPECT = flow.inspect


class WorkflowTest(unittest.TestCase):
    def mock(self, name, **kwargs):
        stub = patch.object(flow, name, **kwargs)
        self.addCleanup(stub.stop)
        return stub.start()

    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.addCleanup(os.chdir, Path.cwd())
        os.chdir(temp.name)
        flow.GRADLE.parent.mkdir()
        flow.GRADLE.write_text('    versionName = "1.2.3"\n    versionCode = 12\n')
        Path("README.md").write_text(f"当前源码版本为 1.2.3，{flow.target('1.2.3')}")
        flow.BUILD.mkdir()
        flow.ARCHIVE.mkdir()
        self.path = flow.target("1.2.3")
        self.path.write_bytes(b"test apk")
        self.data = dict(source="old", sha256=flow.digest(self.path), upgrade="1.2.2")
        flow.receipt(12).write_text(json.dumps(self.data))
        Path("docs").mkdir()
        Path("docs/agent-handoff.md").write_text("v1.2.3 `12` " + self.data["sha256"])
        self.args = argparse.Namespace(commit="a"*40, version="1.2.3", sha256=self.data["sha256"], notes="测试")
        self.out = self.mock("output", side_effect=AssertionError("禁止外部调用"))
        self.mock("inspect", return_value=(12, "1.2.3"))
        self.mock("source_id", return_value="old")

    def test_bump(self):
        flow.bump("1.2.4")
        self.assertEqual(flow.version(), (13, "1.2.4"))
        if flow.APP == "LifeSkill":
            self.assertIn(str(flow.target("1.2.4")), Path("README.md").read_text())
        with self.assertRaises(ValueError):
            flow.bump("1.2.4")

    def test_reuse_and_reject_stale(self):
        flow.accept()
        flow.source_id.return_value = "changed"
        with self.assertRaises(ValueError):
            flow.accept()

    def test_modified_archive(self):
        self.path.write_bytes(b"changed")
        with self.assertRaises(ValueError):
            flow.saved()

    def test_signature_and_package(self):
        info = f"package: name='{flow.PACKAGE}' versionCode='12' versionName='1.2.3'"
        self.out.side_effect = [info, "Signer #1 certificate SHA-256 digest: wrong"]
        with self.assertRaisesRegex(ValueError, "证书"):
            REAL_INSPECT(self.path)
        self.out.side_effect = [info.replace(flow.PACKAGE, "other")]
        with self.assertRaisesRegex(ValueError, "包名"):
            REAL_INSPECT(self.path)

    def test_upgrade_requires_previous_install(self):
        flow.inspect.side_effect = [(12, "1.2.3"), (11, "1.2.2")]
        self.out.side_effect = ["1", ""]
        with self.assertRaisesRegex(ValueError, "旧版"):
            flow.upgrade("emulator-5554", self.path)

    def prepare_publish(self, existing=None):
        self.mock("check_origin")
        self.mock("git", side_effect=["main", "", self.args.commit])
        self.mock("remote_tag", side_effect=[existing, self.args.commit, self.args.commit])
        self.out.side_effect = None
        self.gh = self.mock("gh", side_effect=[
            '[{"isLatest":true,"tagName":"v1.2.2"}]', "",
            '{"isDraft":true,"isPrerelease":false,"assets":[]}', "", "",
        ])
        self.mock("download")
        self.mock("audit")

    def test_wrong_tag_blocks_push(self):
        self.prepare_publish("b"*40)
        with self.assertRaisesRegex(ValueError, "标签"):
            flow.publish(self.args)
        self.out.assert_not_called()

    def test_no_upgrade_no_push(self):
        self.prepare_publish()
        self.data.pop("upgrade")
        flow.receipt(12).write_text(json.dumps(self.data))
        with self.assertRaisesRegex(ValueError, "覆盖升级"):
            flow.publish(self.args)
        self.out.assert_not_called()

    def test_bad_download_never_publishes_draft(self):
        self.prepare_publish()
        flow.download.side_effect = ValueError("哈希错误")
        with self.assertRaisesRegex(ValueError, "哈希"):
            flow.publish(self.args)
        self.assertNotIn("edit", [call.args[0] for call in self.gh.call_args_list])

    def test_success(self):
        self.prepare_publish()
        flow.publish(self.args)
        self.assertEqual([call.args[0] for call in self.gh.call_args_list],
                         ["list", "create", "view", "upload", "edit"])
        flow.audit.assert_called_once_with(self.args.commit, self.args.sha256)


if __name__ == "__main__":
    unittest.main(buffer=True)
