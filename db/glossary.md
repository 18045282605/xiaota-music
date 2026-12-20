# 术语表（glossary）

新增术语按下面格式补一行；含义拿不准的写「待确认」。

| 术语 | 含义 | 出处 / 备注 |
|---|---|---|
| 3DA | 原车 12 通道直出音频格式 / 链路（HAL `AUDIO_FORMAT_3DA_16BIT`，0x3d000001） | `CON-AUDIO-001` |
| 2ch | 普通立体声回退路由（`route=2ch`） | `CON-AUDIO-002` |
| failedThisBoot | 音频路由本开机失败锁：一旦置位整个进程只能用 2ch | `CON-AUDIO-002` |
| AvtrRoute / Avtr3DA / AvtrEQ / AvtrNcm | 原车音频路由 / 3DA / EQ / 网络音源日志 tag | `VEH-AUDIO-001` |
| DIRECT | AudioFlinger 输出线程类型（`type 1 (DIRECT)`） | `CON-AUDIO-001` |
| NE | 项目文档中的网络音源代号（冷启匿名接口 400） | `MEA-20261220-01` |
| 云屿 | 被测音乐 App（`com.cloudisle.music`），484 / 485 为 versionCode | `MEA-20261220-01` |
| LUFS / TP | 响度 / 真峰值读数 | `MEA-20261220-01` |
| DSP 引擎 | 项目音频处理内核（`avgBlock` / `rt` 倍数等性能指标） | `MEA-20261220-01` |
| 待确认 | 本表未收录的术语请在此登记，不要猜 | — |
