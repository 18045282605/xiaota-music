# db/vehicle · 原车接口与调查

存放原车接口、包名 / 组件、权限、车辆信号、服务 API 等的调查记录。

- 命名：`VEH-<域>-NNN-<slug>.md`，域：`AUDIO` `DISPLAY` `SYS` `SIG` `APP` `UI` `PLAY` `DSP` `MISC`
- 模板：`db/templates/interface.md`
- 写完在 `db/index.json` 登记（`type: interface`），`status` 按 `db/README.md` 的枚举填。
- 本目录当前已有：`VEH-AUDIO-001`（3DA 12 通道直出接口）。
