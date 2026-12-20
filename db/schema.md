# db 条目规范（schema v1.0）

## 1. 通用 front matter

每个条目文件以 YAML front matter 开头：

```yaml
---
id: CON-AUDIO-001                  # 必填，全库唯一，见 §2
title: 3DA 12 通道直出链路可用      # 必填，一句话
 type: conclusion                  # interface | measurement | conclusion | pending
status: verified                   # verified | unverified | not_tested | todo
confidence: high                   # high | medium | low
date: 2026-12-20                   # 首次记录日期 YYYY-MM-DD
updated: 2026-12-20                # 最近修改日期
vehicle: R3258H241597              # 实车 / 设备标识；未上车写 none
tags: [audio, 3da, hal]            # 2–6 个小写标签
source: docs/真车大测试_20261220.md # 出处（文档路径 / 对话日期）
evidence: []                       # 原始产物路径 / 外部位置（可空）
related: []                        # 关联条目 ID
owner: 引擎线                       # 责任线 / 对话
---
```

| 字段 | 必填 | 说明 |
|---|---|---|
| id | 是 | 前缀 + 域 + 序号，见 §2 |
| title | 是 | ≤ 40 字，一句话 |
| type | 是 | `interface` / `measurement` / `conclusion` / `pending` |
| status | 是 | `verified` / `unverified` / `not_tested` / `todo` |
| confidence | 是 | `high` / `medium` / `low` |
| date / updated | 是 | YYYY-MM-DD |
| vehicle | 否 | 实测车架号或设备号；未上车写 `none` |
| tags | 是 | 2–6 个 |
| source | 是 | 文档路径或对话日期 |
| evidence | 是 | 原始文件路径 / 链接；没有写 `[]` |
| related | 否 | 关联条目 ID 列表 |
| owner | 否 | 责任线 |

## 2. ID 规则

格式：`<前缀>-<域>-<序号>`

- 前缀：`VEH` 原车接口 / 调查、`MEA` 实测记录、`CON` 结论、`PND` 未实测 / 未进行
- 域：`AUDIO` `DISPLAY` `SYS` `SIG` `APP` `UI` `PLAY` `DSP` `MISC`
- 实测记录：`MEA-YYYYMMDD-NN`（例 `MEA-20261220-01`）
- 其他：三位序号，例 `CON-AUDIO-001`、`PND-AUDIO-011`

## 3. 索引 index.json 格式

```json
{
  "schema_version": "1.0",
  "updated": "YYYY-MM-DD",
  "status_enum": ["verified", "unverified", "not_tested", "todo"],
  "counts": {"verified": 0, "unverified": 0, "not_tested": 0, "todo": 0},
  "entries": [
    {
      "id": "CON-AUDIO-001",
      "title": "…",
      "type": "conclusion",
      "status": "verified",
      "confidence": "high",
      "date": "2026-12-20",
      "tags": ["audio", "3da"],
      "path": "db/verified/CON-AUDIO-001-3da-direct-path.md",
      "summary": "≤ 80 字摘要",
      "source": "docs/真车大测试_20261220.md"
    }
  ]
}
```

## 4. 状态判定标准

- `verified`：有原始产物（logcat / dumpsys / 截图 / 测量数据）可直接复核，且至少一次实车或实测复现。
- `unverified`：只有记录、推断或单次观察，没有原始产物，或存在反例未澄清。
- `not_tested`：接口 / 方案成立或有线索，但没在实车上执行验证。
- `todo`：还没开始的调查、开发或待拍板事项。

## 5. 模板

- 原车接口 / 调查 → `db/templates/interface.md`
- 实车实测记录 → `db/templates/measurement.md`
- 结论（已验证 / 未验证）→ `db/templates/conclusion.md`
- 未实测 / 未进行 → `db/templates/pending.md`
