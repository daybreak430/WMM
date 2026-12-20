"""只读检查新增文案。只报告位置和规则，不输出原文。"""
from pathlib import Path
import re
import subprocess

RULES = [
    (r"登陆账号|帐户", "核对「登录」「账户」用词"),
    (r"操作成功成功|保存成功成功|[，。]{2,}", "检查重复用字或标点"),
    (r"优化用户体验|修复已知问题|全面提升", "说明具体变化"),
    (r"退款收入|还款本金.*支出|识别成功.*已记账", "核对退款、还款口径和记账确认状态"),
]


def review(source, number, line):
    if source.endswith(".kt"):
        line = " ".join(re.findall(r'"((?:\\.|[^"\\])*)"', line))
    else:
        line = re.sub(r"\x60[^\x60]*\x60|https?://\S+", "", line)
    for pattern, hint in RULES:
        if re.search(pattern, line):
            print(f"文案建议 {source}:{number} {hint}")


def git_bytes(*args):
    return subprocess.check_output(["git", *args])


def check(base="HEAD", notes=None):
    if notes is not None:
        for number, line in enumerate(notes.splitlines(), 1):
            review("更新说明", number, line)
        return
    revision = git_bytes("rev-parse", "--verify", "--end-of-options", base + "^{commit}").strip().decode()
    paths = ["*.md", "app/src/main/*.kt"]
    changes = git_bytes("diff", "--no-ext-diff", "--no-textconv", "--no-color",
                        "--src-prefix=a/", "--dst-prefix=b/", "--unified=0", revision, "--", *paths)
    number = None
    for line in changes.decode(errors="replace").split("\n"):
        if line.startswith("diff --git "):
            number = None
        elif number is None and line.startswith("+++ "):
            source = line[4:].rstrip("\t").strip('"').removeprefix("b/")
        elif line.startswith("@@ "):
            number = int(line.split()[2].split(",")[0])
        elif number is not None and line.startswith("+"):
            review(source, number, line[1:])
            number += 1
    for name in git_bytes("ls-files", "--others", "--exclude-standard", "-z", "--", *paths).split(b"\0"):
        if name:
            path = Path(name.decode())
            if path.is_file() and not path.is_symlink():
                with path.open(errors="replace") as lines:
                    for number, line in enumerate(lines, 1):
                        review(str(path), number, line)
