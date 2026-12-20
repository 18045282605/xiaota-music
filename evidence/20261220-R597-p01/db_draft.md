# db 变更建议（20261220-R597-p01；2026-12-20 15:25 勘误后）

- `MEA-20261220-08`（`db/measured/`）：保留原始读数，但定位结论已撤回；`status=unverified`、`confidence=low`，正文顶部加撤回声明。
- 更新 `PND-AUDIO-004`：阶段一不再表述为“完成”，改为“有受混杂的探索数据，待受控复测”；余 25 喇叭映射。
- 更新 `PND-AUDIO-031`：明确不得引用已撤回的 ch10/ch11 对调等结论；验收闭环仍待做。
- 更新 `PND-AUDIO-002`：阶段一采集不视为有效映射回采。
- 不新增 verified 结论；`db/index.json` 计数 `verified 35→34`、`unverified 4→5`。
- PR #2 转 draft，复测闭环前不合并。