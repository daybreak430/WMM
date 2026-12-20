# WMM 自动化工作流

阶段按 [协作说明](../AGENTS.md) 判断。每个仓库独立运行，无须其他项目。以下子命令统一加前缀 `python3 scripts/workflow.py`。使用 Python 3.11+ 标准库、Android Studio JBR 和 Android SDK；发布另需 Git、gh、curl。自动读取 macOS 常用路径。成功只输出摘要，异常按提示查看本次 build 日志，不发送原始敏感信息。

## 中文文案检查

- 日常按[产品语言规范](copywriting.md)核对本次变化。使用 [tech-doc-style-chinese](https://github.com/Fenng/Tech-Doc-Style-Chinese) 时，按需对目标 Markdown 运行 Skill 目录下的 `python3 -B scripts/lint_copy_rules.py --typography 文件路径`，人工复核结果。
- `dev`、`check` 和 `accept` 自带独立的轻量提示，默认比较 HEAD 与当前工作区，含未跟踪文件。检查 Markdown 和 app/src/main 下 Kotlin 单行字符串中的部分常见问题。多行模板、资源、代码示例和真实业务状态需另行复核。提示不改文件、不阻断构建。
- 阶段验收用 `accept --copy-base 上次验收提交` 包含已提交的累计变化。首次验收没有基线时手工核对范围。正式发布前核对更新说明中的功能、限制和版本，`publish` 仅对传入的说明补充提示。检查不改变发布授权。

## 日常开发

- `status` 查分支、版本、最近提交、工作区和暂存差异格式。另审阅实际变更和新增文件。仅修改工程规则、脚本或文档时用 `check` 做本地引用、差异、Shell 语法和离线流程测试，不升级产品版本。
- `dev '*LedgerRulesTest'` 编译并运行相关单测，可传多个过滤条件。单独 `dev` 只编译，`dev '*'` 跑全部单测。`report` 仅汇总上次 XML，筛选结果不能当全量。
- `device emulator-5554 'com.wmm.ledger.CreditTransferUiTest'` 在指定测试设备覆盖安装 Debug 及测试包，可传多个类或类#方法。替换实际设备序列号。命令不清数据、不卸载；测试自身可能修改测试数据。另验收受影响交互。
- WMM 仅向 `com.wmm.ledger.debug.test` 发送 instrumentation，升级测试使用 `com.wmm.ledger`。按[业务规则](architecture.md)验证退款、转账和余额重算，涉及导入、备份、SQLCipher 或权限时另测旧数据与拒绝授权。真机只用专用测试账本。

## 阶段验收

1. 检查本地及远端既有版本、上次验收范围和待推送提交。新版本执行 `bump X.Y.Z`，默认递增补丁号，versionCode 加一。失败重试不重复升版。
2. `accept` 跑全量单测、Debug 构建、原签名脚本，验证包名、双版本号和固定证书。签名脚本通过内部 archive 子命令原子归档到 `release/WMM-<版本>-release.apk`，禁止覆盖，不删除历史包。用 `verify` 单独核验。仅直接运行签名脚本不生成完整验收记录。
3. 用安装了当前线上原版的专用设备执行 `upgrade SERIAL release/WMM-<旧版本>-release.apk`。核对安装前后设备 APK 与本地文件的哈希，拒绝首次安装、降级、证书不符。另行打开验证功能、数据和迁移。
4. WMM 使用本机原项目密钥库和登录钥匙串。保留 16 KB 对齐校验；材料缺失时只恢复原件。无须修改 README 中稳定的 latest 下载链接。
5. `build/WMM-v<code>.json` 保存构建输入摘要、APK 哈希及成功的升级基线。相同输入可复用。摘要不含被忽略的本地配置或工具链，环境变化要单独核对。证据丢失或有冲突时保留原包，核实来源后恢复证据或在新版本重做验收，不伪造记录。提交前核对文档、差异和测试，禁止混入其他工作。

## 正式发布

Android 更新默认走到本阶段，尊重用户明确限制。只在本轮交付范围和升级验证都已确认、当前 main 干净时执行。使用验收哈希、版本、审阅后的完整提交 SHA 和公开更新说明。

```sh
python3 scripts/workflow.py publish --version "$VERSION" --commit "$COMMIT" --sha256 "$SHA256" --notes "$NOTES"
```

脚本校验 origin、线上最新版和同名标签，推送 main 与对应轻量标签，在 GitHub 草稿上传原包并回下载校验，正式发布后再核对标签、公开附件和 SHA-256。禁止强推、移动标签或替换冲突附件。续做前先检查远端状态，存在本次草稿时核对内容再重试；已正式发布则只查验。远端状态不确定时不可声称成功。

只读命令 `audit <完整发布提交SHA>` 使用当前版本本地 APK 核验公开 Release，适用于旧包或发布后文档提交。交付注明实际链接、验证结果与缺口。
