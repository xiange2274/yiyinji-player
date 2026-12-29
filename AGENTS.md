# 译音姬（Yiyinji Player）Agent 工作守则

1. **开工前先读简报**：开始任何分析或改动前，先阅读根目录 `PROJECT_BRIEF.md`。
2. **收尾必记日志**：每次完成有意义的功能、修复或重构并准备 `git commit` 时，在 `PROJECT_BRIEF.md` 的变更日志顶部追加 1 行记录。
3. **严守纯净合规红线**：
   - 本软件为纯本地 + 标准 WebDAV 通用音频播放器，绝不接入任何特定版权/内容站点接口或专有协议；
   - UI 界面禁止出现「官方」二字，不加回过程 Toast，保持纯正 Google Material 3 风格；
   - 绝不硬编码任何 API Key、密码、本机绝对路径或敏感引导词；
   - 绝不提交 `local.properties`、`keystore/` 与构建产物 APK；
   - 纯本地 Git，不擅自 `git push`，绝不执行 `git clean -fdx`。
