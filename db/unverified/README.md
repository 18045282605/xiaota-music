# db/unverified · 未验证结论

**判定标准**：有线索、推断或记录，但没有原始产物复核，或存在反例未澄清。

- 命名：`CON-<域>-NNN-<slug>.md`
- 模板：`db/templates/conclusion.md`
- 正文必须写清「为什么未验证」与「需要什么证据才能升 verified」。
- 升级为 verified 时：文件移到 `db/verified/`，更新 `index.json` 的 `path` 与 `counts`。
- 本目录当前已有：`CON-AUDIO-003`（原厂 SDK App 进程内可用性）。
