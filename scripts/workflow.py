"""Android 开发、验收和 GitHub 交付。仅 publish 写入远端。"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
BUILD = Path("build")
GRADLE = Path("app/build.gradle.kts")
ARCHIVE = Path("release")
OUTPUT = Path("app/build/outputs/apk")
APP = "WMM"
REPO = "daybreak430/" + APP
PACKAGE = "com.wmm.ledger"
DEBUG = PACKAGE + ".debug"
RUNNER = "androidx.test.runner.AndroidJUnitRunner"
CERT = "f4d0c7c42516ab70f41f4b145f291167a755ed0e307f508ce13940c1870be881"
VERSION = r"\d+\.\d+\.\d+"


def require(condition, message):
    if not condition:
        raise ValueError(message)


def output(*args):
    # 正常时避免重复输出 JDK 启动警告，失败时只报告命令和状态。
    return subprocess.check_output(args, text=True, stderr=subprocess.PIPE).strip()


def configure():
    java = Path("/Applications/Android Studio.app/Contents/jbr/Contents/Home")
    if java.exists():
        os.environ.setdefault("JAVA_HOME", str(java))
    sdk = Path(os.getenv("ANDROID_HOME") or os.getenv("ANDROID_SDK_ROOT") or
               Path.home() / "Library/Android/sdk")
    os.environ.setdefault("ANDROID_HOME", str(sdk))
    tools = [p for p in (sdk / "build-tools").glob("*") if re.fullmatch(VERSION, p.name)]
    paths = [sdk / "platform-tools"]
    if tools:
        paths.append(max(tools, key=lambda p: tuple(map(int, p.name.split(".")))))
    if os.getenv("JAVA_HOME"):
        paths.insert(0, Path(os.environ["JAVA_HOME"]) / "bin")
    os.environ["PATH"] = os.pathsep.join([*map(str, paths), os.environ["PATH"]])


def version():
    source = GRADLE.read_text()
    codes = re.findall(r"(?m)^\s*versionCode = (\d+)$", source)
    names = re.findall(r'(?m)^\s*versionName = "(' + VERSION + ')"$', source)
    require(len(codes) == len(names) == 1, "无法确定唯一版本")
    return int(codes[0]), names[0]


def target(name):
    return ARCHIVE / f"{APP}-{name}-release.apk"


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def source_id():
    # 只记录可版本化的构建输入摘要，不读取被忽略的本机配置或凭据。
    paths = subprocess.check_output([
        "git", "ls-files", "--cached", "--others", "--exclude-standard", "-z", "--",
        "app", "scripts/build-release.sh", "gradle", "gradlew", "gradlew.bat", "*.gradle.kts", "gradle.properties",
    ]).split(b"\0")
    fingerprint = hashlib.sha256()
    for raw in sorted(set(paths) - {b""}):
        path = Path(os.fsdecode(raw))
        if path.is_file():
            fingerprint.update(raw + b"\0" + digest(path).encode())
    return fingerprint.hexdigest()


def receipt(code):
    return BUILD / f"{APP}-v{code}.json"


def inspect(path, formal=True):
    require(path.is_file() and not path.is_symlink(), f"缺少安全的 APK 文件 {path}")
    info = output("aapt", "dump", "badging", path)
    match = re.search(r"^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", info, re.M)
    require(match and match[1] == (PACKAGE if formal else DEBUG), f"包名不匹配 {path}")
    if formal:
        cert = output("apksigner", "verify", "--print-certs", path)
        require(re.findall(r"Signer #\d+ certificate SHA-256 digest: (\w+)", cert) == [CERT],
                f"正式证书不匹配 {path}")
    return int(match[2]), match[3]


def report():
    files = list(Path("app/build/test-results/testDebugUnitTest").glob("TEST-*.xml"))
    require(files, "未找到单测报告")
    suites = [ET.parse(path).getroot() for path in files]
    total, failed, errors, skipped = [sum(int(s.get(key, 0)) for s in suites)
                                      for key in ("tests", "failures", "errors", "skipped")]
    print(f"单测 {total}，失败 {failed}，错误 {errors}，跳过 {skipped}")
    require(total > skipped and not failed + errors, "单测未通过或无有效测试")


def logged(args, env=None, device=False):
    BUILD.mkdir(exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=BUILD, suffix=".log", delete=False) as log:
        result = subprocess.run(args, stdout=log, stderr=subprocess.STDOUT, env=env)
    path = Path(log.name)
    require(result.returncode == 0, f"执行失败，详见 {path}")
    if device:
        text = path.read_text(errors="replace")
        passed = re.search(r"^OK \(([1-9]\d*) tests?\)", text, re.M)
        require(passed and "FAILURES!!!" not in text and "INSTRUMENTATION_FAILED" not in text,
                f"设备验收未通过，详见 {path}")
        print("设备", passed[0])
    path.unlink()


def gradle(*tasks):
    logged(["gradlew.bat" if os.name == "nt" else "./gradlew", *tasks])
    print("Gradle 通过", " ".join(tasks))
    if ":app:testDebugUnitTest" in tasks:
        report()


def device_tests(serial, cases):
    require(not serial.startswith("-"), "请指定设备序列号")
    require(all(re.fullmatch(r"[\w.]+(?:#\w+)?", case) for case in cases), "请指定测试类或类#方法")
    adb = ["adb", "-s", serial]
    require(output(*adb, "shell", "getprop", "sys.boot_completed") == "1", "设备尚未启动")
    gradle(":app:assembleDebug", ":app:assembleDebugAndroidTest")
    require(inspect(OUTPUT / "debug/app-debug.apk", False) == version(), "调试包版本不一致")
    for apk in ("debug/app-debug.apk", "androidTest/debug/app-debug-androidTest.apk"):
        require("Success" in output(*adb, "install", "-r", OUTPUT / apk), "Debug 安装失败")
    logged([*adb, "shell", "am", "instrument", "-w", "-e", "class", ",".join(cases),
            DEBUG + ".test/" + RUNNER], device=True)


def bump(name):
    code, old = version()
    require(re.fullmatch(VERSION, name) and numbers(name) > numbers(old), "请输入更高的三段版本号")
    require(not target(name).exists(), "已有同名包")
    original = GRADLE.read_text()
    changed = original.replace(f'versionName = "{old}"', f'versionName = "{name}"', 1)
    GRADLE.write_text(changed.replace(f"versionCode = {code}", f"versionCode = {code+1}", 1))
    print(f"{name} ({code+1})，尚未构建")


def numbers(name):
    return tuple(map(int, name.split(".")))


def verify():
    code, name = version()
    path = target(name)
    require(inspect(path) == (code, name), "正式包版本不符")
    sha = digest(path)
    print(f"{path} ({code}) {path.stat().st_size} bytes 证书通过 SHA-256 {sha}")
    return sha


def saved():
    code, name = version()
    record = receipt(code)
    require(record.is_file(), "缺少验收记录，请运行 accept")
    data = json.loads(record.read_text())
    require(data["source"] == source_id() and data["sha256"] == verify(), "源码或 APK 与验收记录不符")
    return data


def accept():
    code, name = version()
    if target(name).exists():
        saved()
        print("已复用验收包，未重新签名")
        return
    source = source_id()
    gradle(":app:testDebugUnitTest", ":app:assembleDebug")
    require(inspect(OUTPUT / "debug/app-debug.apk", False) == (code, name), "Debug 版本不符")
    logged(["./scripts/build-release.sh"])
    sha = verify()
    require(source == source_id(), "构建输入变化，不能用于发布")
    receipt(code).write_text(json.dumps({"source": source, "sha256": sha}) + "\n")
    print("还需验证正式包覆盖升级及受影响流程")


def upgrade(serial, previous):
    require(re.fullmatch(r"[\w.:_-]+", serial) and not serial.startswith("-"), "请指定测试设备")
    data = saved()
    code, name = version()
    old_code, old_name = inspect(previous)
    require(old_code < code and numbers(old_name) < numbers(name), "基线必须是旧版正式包")
    adb = ["adb", "-s", serial]
    require(output(*adb, "shell", "getprop", "sys.boot_completed") == "1", "设备未就绪")
    # 专用验收设备须已安装指定旧版，避免把首次安装或 Debug 覆盖当作升级。
    def installed_hash():
        paths = output(*adb, "shell", "pm", "path", PACKAGE).splitlines()
        require(len(paths) == 1 and paths[0].startswith("package:/"), "请先在测试设备安装旧版正式包")
        with tempfile.TemporaryDirectory(dir=BUILD) as temp:
            apk = Path(temp) / "installed.apk"
            output(*adb, "pull", paths[0][8:], apk)
            return digest(apk)

    require(installed_hash() == digest(previous), "设备与指定旧包不一致，停止安装")
    require("Success" in output(*adb, "install", "-r", target(name)), "升级失败")
    require(installed_hash() == data["sha256"], "设备上的新版与验收包不一致")
    data["upgrade"] = old_name
    receipt(code).write_text(json.dumps(data) + "\n")
    print(f"{old_name} → {name} 覆盖升级成功，另核验数据保留与核心交互")


def git(*args):
    return output("git", *args)


def remote_tag(tag):
    refs = git("ls-remote", "--tags", "origin", "refs/tags/" + tag, "refs/tags/" + tag + "^{}")
    rows = dict(row.split()[::-1] for row in refs.splitlines())
    return rows.get("refs/tags/" + tag + "^{}") or rows.get("refs/tags/" + tag)


def check_origin():
    for flags in ([], ["--push"]):
        urls = git("remote", "get-url", *flags, "--all", "origin").splitlines()
        require(len(urls) == 1 and urls[0].removesuffix(".git") in
                ("https://github.com/" + REPO, "git@github.com:" + REPO), "origin 与项目不符")


def gh(*args):
    return output("gh", "release", *args, "--repo", "github.com/" + REPO)


def release_info(tag):
    return json.loads(gh("view", tag, "--json", "tagName,isDraft,isPrerelease,assets,url"))


def download(tag, path, sha, public):
    with tempfile.TemporaryDirectory(dir=BUILD) as temp:
        copy = Path(temp) / path.name
        if public:
            url = f"https://github.com/{REPO}/releases/download/{tag}/{path.name}"
            output("curl", "--disable", "--fail", "--silent", "--location", "--proto", "=https",
                   "--retry", "3", "--max-time", "180", "--output", copy, url)
        else:
            gh("download", tag, "--pattern", path.name, "--dir", temp)
        require(digest(copy) == sha, "远端附件哈希不一致，禁止覆盖")


def audit(commit, sha):
    check_origin()
    name = version()[1]
    tag = "v" + name
    path = target(name)
    info = release_info(tag)
    require(remote_tag(tag) == commit, "标签提交不符")
    require(info["tagName"] == tag and not info["isDraft"] and not info["isPrerelease"], "未正式发布")
    require(sum(asset["name"] == path.name for asset in info["assets"]) == 1, "附件不匹配")
    BUILD.mkdir(exist_ok=True)
    download(tag, path, sha, True)
    print(info["url"], commit, "公开下载 SHA-256 一致")


def publish(args):
    check_origin()
    code, name = version()
    path = target(name)
    tag = "v" + name
    data = saved()
    require(data.get("upgrade") and args.version == name and args.sha256 == data["sha256"],
            "缺少覆盖升级记录或版本、哈希不符")
    require(args.notes.strip() and git("branch", "--show-current") == "main" and
            not git("status", "--porcelain"), "需提供更新说明并在干净的 main 上发布")
    commit = git("rev-parse", "HEAD")
    require(commit == args.commit, "必须指定当前已审阅提交的完整 SHA")
    existing = remote_tag(tag)
    require(not existing or existing == commit, "远端同名标签指向其他提交")
    releases = json.loads(gh("list", "--limit", "100", "--json", "tagName,isDraft,isLatest"))
    current = next((r for r in releases if r["tagName"] == tag), None)
    if current and not current["isDraft"]:
        return audit(commit, data["sha256"])
    latest = next((r["tagName"] for r in releases if r["isLatest"]), "")
    require(latest == "v" + data["upgrade"] and numbers(name) > numbers(latest[1:]),
            "须基于当前线上正式版验证覆盖升级")
    # 只推已审阅提交。禁止强推、移动标签和覆盖同名附件。
    output("git", "push", "--no-follow-tags", "origin", commit + ":refs/heads/main")
    if not existing:
        output("git", "push", "--no-follow-tags", "origin", commit + ":refs/tags/" + tag)
    require(remote_tag(tag) == commit, "远端标签校验失败")
    if not current:
        gh("create", tag, "--draft", "--verify-tag", "--title", APP + " " + name, "--notes", args.notes)
    info = release_info(tag)
    require(info["isDraft"] and not info["isPrerelease"] and
            all(asset["name"] == path.name for asset in info["assets"]), "请先核对已有草稿")
    if not info["assets"]:
        gh("upload", tag, str(path))
    download(tag, path, data["sha256"], False)
    require(remote_tag(tag) == commit, "草稿验证期间标签变化")
    gh("edit", tag, "--draft=false", "--notes", args.notes)
    audit(commit, data["sha256"])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    for cmd in ("status", "check", "report", "accept", "verify"):
        subcommand = commands.add_parser(cmd)
        if cmd == "accept":
            subcommand.add_argument("--copy-base", default="HEAD", help="累计文案检查的起始提交")
    commands.add_parser("archive").add_argument("apk", type=Path)
    commands.add_parser("bump").add_argument("name")
    commands.add_parser("dev").add_argument("tests", nargs="*")
    device = commands.add_parser("device")
    device.add_argument("serial")
    device.add_argument("cases", nargs="+")
    up = commands.add_parser("upgrade")
    up.add_argument("serial")
    up.add_argument("previous", type=Path)
    commands.add_parser("audit").add_argument("commit")
    release = commands.add_parser("publish")
    for key in ("version", "commit", "sha256", "notes"):
        release.add_argument("--" + key, required=True)
    args = parser.parse_args()
    os.chdir(ROOT)
    configure()
    cmd = args.command
    if cmd in ("check", "dev", "accept", "publish"):
        import review_copy

        review_copy.check(getattr(args, "copy_base", "HEAD"), getattr(args, "notes", None))
    if cmd in ("status", "check"):
        print(APP, version(), git("log", "-1", "--oneline"), git("status", "-sb"), sep="\n")
        for flags in ([], ["--cached"]):
            subprocess.run(["git", "diff", "--check", *flags], check=True)
        if cmd == "check":
            for name in ("AGENTS.md", "README.md", "docs/workflow.md"):
                doc = Path(name)
                for link in re.findall(r"\]\(([^)# ]+)", doc.read_text()):
                    if "://" not in link:
                        require((doc.parent / link).exists(), f"失效引用 {name} → {link}")
            subprocess.run(["bash", "-n", "scripts/build-release.sh"], check=True)
            subprocess.run([sys.executable, "-B", "scripts/test_workflow.py"], check=True)
    elif cmd == "dev":
        require(all(re.fullmatch(r"[\w.*$]+", case) for case in args.tests), "无效测试名")
        filters = [arg for case in args.tests for arg in ("--tests", case)]
        gradle(":app:compileDebugKotlin", *([":app:testDebugUnitTest", *filters] if filters else []))
    elif cmd == "device":
        device_tests(args.serial, args.cases)
    elif cmd == "upgrade":
        upgrade(args.serial, args.previous)
    elif cmd == "archive":
        code, name = version()
        require(inspect(args.apk) == (code, name), "签名包版本不符")
        require(not ARCHIVE.is_symlink(), "归档目录不能是链接")
        # 临时包和归档在同一个分区，原子创建且不覆盖同名文件。
        os.link(args.apk, target(name))
        verify()
    elif cmd == "bump":
        bump(args.name)
    elif cmd == "audit":
        audit(args.commit, verify())
    elif cmd == "publish":
        publish(args)
    else:
        {"accept": accept, "report": report, "verify": verify}[cmd]()


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, subprocess.CalledProcessError, ET.ParseError) as error:
        sys.exit(str(error))
