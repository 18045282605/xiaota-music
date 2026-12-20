# db/not-tested · 未实测

**判定标准**：接口 / 方案成立或有线索，但还没在实车上执行验证。

- 命名：`PND-<域>-NNN-<slug>.md`
- 模板：`db/templates/pending.md`（`status: not_tested`）
- 验收完成后：写实测记录到 `db/measured/`，把原条目改 `status` 并挪到 `db/verified/` 或 `db/unverified/`（或直接关闭并在正文注明结果 ID）。
- 本目录当前已有：`PND-AUDIO-001`（150 包自检）、`PND-AUDIO-002`（12 通道回采）、`PND-AUDIO-003`（30 分钟长稳）。
