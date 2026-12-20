# db/measured · 实车实测记录

每次实车 / 台架测试落一篇，文件名 `MEA-YYYYMMDD-NN-<slug>.md`。

- 模板：`db/templates/measurement.md`
- 必须写清：被测对象与版本、实车 / 系统版本、取证方式（logcat 流式落盘 / dumpsys / 截图 / 测量 JSON）、按严重度分级的观察。
- 原始大文件不入库；在 front matter 的 `evidence` 写外部位置（PC 路径 / 网盘）+ sha256。
- 写完在 `db/index.json` 登记（`type: measurement`）。
- 本目录当前已有：`MEA-20261220-01`（云屿 484 · 3DA 看门狗误判）。
