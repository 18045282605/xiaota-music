# 小塔音乐 · 知识数据库（db/）

本目录是「小塔音乐 / AURORA-06」项目的**长期记忆库**：原车接口调查、实车实测数据、已验证 / 未验证结论、未实测与待办，统一用 Markdown + YAML front matter 存放，供人与 AI 模型（豆包 / Claude / GPT 等）直接阅读和检索。

> 仓库是唯一事实源：对话里说过的结论，只有落到 `db/` 并在 `index.json` 登记，才算入库。
>
> 跨项目的过程知识总账（云屿音乐落地、QQ 车机版注入/卡片线、三音源实测、空间音频边界等）与原始备忘归档在 `../knowledge/README.md`；本目录仍负责「一条结论一条目」的结构化事实与证据。

## AI 读取协议（先读这里）

1. 先读 `db/index.json`：拿到全部条目的 `id / title / status / tags / path / summary`，按需筛选，不要一上来全量翻文件。
2. 按 `path` 打开对应条目：front matter 是机器字段，正文是人读说明。
3. 术语 / 缩写查 `db/glossary.md`。
4. 引用结论时给出 `id` + `path` + `status` + `evidence`（原始产物位置）。
5. 找不到对应条目 → 记到 `db/todo/` 或问维护者；**不要用猜测填空白**。

## 状态枚举（status）

| status | 含义 | 存放目录 |
|---|---|---|
| `verified` | 已验证结论：有实车 / 实测原始产物支撑，可回查证据 | `db/verified/`、`db/vehicle/` |
| `unverified` | 未验证结论：有线索、推断或记录，但没有原始产物复核 | `db/unverified/` |
| `not_tested` | 未实测：接口 / 方案已有，但还没在车上跑过 | `db/not-tested/` |
| `todo` | 未进行：计划中、还没开始的调查或开发项 | `db/todo/` |

> `db/vehicle/` 是原车接口与调查，`db/measured/` 是实车实测记录；两者也用同一套 `status` 字段标注可信度。

## 目录

```
db/
├── README.md       ← 本文件（入口）
├── schema.md       ← 字段规范、ID 规则、索引格式
├── index.json      ← 机器可读总索引（声学/工程条目；外部资源另有 resources/catalog.json）
├── glossary.md     ← 术语 / 缩写
├── templates/      ← 条目模板（interface / measurement / conclusion / pending）
├── vehicle/        ← 原车接口与调查（VEH-<域>-NNN）
├── measured/       ← 实车实测记录（MEA-YYYYMMDD-NN）
├── verified/       ← 已验证结论（CON-<域>-NNN）
├── unverified/     ← 未验证结论（CON-<域>-NNN）
├── not-tested/     ← 未实测项（PND-<域>-NNN）
├── todo/           ← 未进行 / 待办项（PND-<域>-NNN）
└── resources/      ← 外部开源资源库（链接 / 许可 / 可抄清单；`catalog.json` 为 AI 机器目录）
```

## 维护规则

- **一结论一条目**：一个 md 只讲一件事；ID 终身不变，结论更新改正文 + 更新 `updated`，不要复用旧 ID。
- **证据优先**：`evidence` 写原始产物（logcat 片段、dumpsys、截图、测量 JSON）的仓库路径或外部位置 + sha256；没有证据只能放 `unverified` / `not_tested`。
- **状态升级要移动文件**：`unverified → verified` 时把文件移到 `db/verified/`，同步改 `index.json` 的 `path` 与 `counts`。
- **新增 / 修改条目后必须更新 `index.json`**（一个 commit 里做完）。
- **不删旧结论**：被推翻的结论改 `status` 并在正文顶部写「已被 <ID> 推翻（日期）」，保留历史。
- **大文件不入库**：几十 MB 的 logcat / 录屏 / APK 放 PC 本地或网盘，条目里写外部位置 + sha256，摘要入正文。
- 不写密钥、token、账号等敏感信息。
- 提交信息：`db: 新增 <ID> <标题>` / `db(<ID>): 更新 <说明>`。

## 按问题找入口

| 想知道… | 先看 |
|---|---|
| 3DA 12 通道链路是什么、车上通不通 | `db/vehicle/`、`db/verified/` 的 `*AUDIO*` |
| 12-20 实车大测试测了什么、证据在哪 | `db/measured/MEA-20261220-*` |
| 还有哪些没测 / 没做 | `db/not-tested/`、`db/todo/` |
| 原厂 SDK 反射能不能用 | `db/unverified/CON-AUDIO-003-*` |
| 外部开源播放器/音源哪些能抄、什么许可 | `db/resources/README.md`、`db/resources/catalog.json` |
| 主流音乐 App 全景声真假、QQ Q001/Q003/Q005 区别 | `CON-AUDIO-024`、`CON-AUDIO-025`、`MEA-20261220-08` |
