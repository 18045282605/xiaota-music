# db/verified · 已验证结论

**判定标准**：有实车 / 实测原始产物（logcat / dumpsys / 截图 / 测量数据）可直接复核，且至少复现一次。

- 命名：`CON-<域>-NNN-<slug>.md`
- 模板：`db/templates/conclusion.md`
- 写入时必须填 `evidence`（原始产物路径 / 外部位置 + sha256）与 `source`。
- 状态变化（被推翻）→ 移到 `db/unverified/` 或改 `status`，在正文顶部注明。
- 本目录当前已有：`CON-AUDIO-001`、`CON-AUDIO-002`。
