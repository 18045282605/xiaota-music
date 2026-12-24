# db/unverified · 未验证结论

**判定标准**：有线索、推断或记录，但没有原始产物复核，或存在反例未澄清。

- 命名：`CON-<域>-NNN-<slug>.md`
- 模板：`db/templates/conclusion.md`
- 正文必须写清「为什么未验证」与「需要什么证据才能升 verified」。
- 升级为 verified 时：文件移到 `db/verified/`，更新 `index.json` 的 `path` 与 `counts`。
- 本目录当前已有：`CON-AUDIO-003`（原厂 SDK App 进程内可用性）等 10 个 CON 条目。
- 特例：`PND-AUDIO-077`（外部单点参考样本，2026-12-25 经项目负责人确认）按负责人指示存放于本目录而非 `db/todo/`——type=pending、status=unverified；为「外部单点参考、不可作校准、不可直接反推 12ch PEQ」的参考样本，非待办任务。
