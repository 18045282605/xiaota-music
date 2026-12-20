# db/todo · 未进行 / 待办

**判定标准**：计划中、还没开始的调查、开发或待拍板事项。

- 命名：`PND-<域>-NNN-<slug>.md`
- 模板：`db/templates/pending.md`（`status: todo`）
- 开工后把状态改成 `not_tested` 并移到 `db/not-tested/`；完成后按结果挪到 `db/verified/` 或 `db/unverified/`，并在正文写结果条目 ID。
- 本目录当前已有：`PND-AUDIO-011`（485 复验）、`PND-AUDIO-012`（原厂快照 / 9 段留底）、`PND-AUDIO-013`（切路由即时生效）。
