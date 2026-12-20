# 术语表（glossary）

新增术语按下面格式补一行；含义拿不准的写「待确认」。

| 术语 | 含义 | 出处 / 备注 |
|---|---|---|
| 3DA | 原车 12 通道直出音频格式 / 链路（HAL `AUDIO_FORMAT_3DA_16BIT`，0x3d000001） | `CON-AUDIO-001` |
| 2ch | 普通立体声回退路由（`route=2ch`） | `CON-AUDIO-002` |
| failedThisBoot | 音频路由本开机失败锁：一旦置位整个进程只能用 2ch | `CON-AUDIO-002` |
| AvtrRoute / Avtr3DA / AvtrEQ / AvtrNcm | 原车音频路由 / 3DA / EQ / 网络音源日志 tag | `VEH-AUDIO-001` |
| DIRECT | AudioFlinger 输出线程类型（`type 1 (DIRECT)`）；也指 `SpatialRenderer` 的 12ch 直通预设 | `CON-AUDIO-001`、`CON-DSP-001` |
| NE | 项目文档中的网络音源代号（冷启匿名接口 400） | `MEA-20261220-01` |
| 云屿 | 被测音乐 App（`com.cloudisle.music`），484 / 485 为 versionCode | `MEA-20261220-01` |
| LUFS / TP | 响度 / 真峰值读数 | `MEA-20261220-01` |
| DSP 引擎 | 项目音频处理内核（`avgBlock` / `rt` 倍数等性能指标） | `MEA-20261220-01` |
| HYBRID / FACTORY_IN_CHAIN | 原厂 DSP 在 3DA 12ch 输出后级仍生效（EQ b0–b7、声场）；自研引擎做前级，原厂后级需显式 pin/恢复 | `CON-AUDIO-004`–`007`、`MEA-20261220-02` |
| p22 / scan | 3DA 测试探针 `com.probe.p22`；`scan` 模式为 12 路逐通道 30–16 kHz / 2s 对数扫频 | `MEA-20261220-03`、`CON-AUDIO-008` |
| G0–G3 | P0 full2 实验分组：G0 原厂快照、G1 声场五态、G2 九段 EQ ±3dB、G3 四开关 0↔1 | `MEA-20261220-02` |
| 16ch / SpatialRenderer | 16 路内部母线（B0–B11 + O0–O3）→ 12ch 输出；仅实验/内部，不是最终 3DA 输出 | `VEH-AUDIO-003`、`CON-AUDIO-010`、`CON-DSP-001` |
| provisional | 临时初值：from_cloudisle 的 layout/延时/目标曲线/模态均 provisional，不代表实测最终值 | `VEH-AUDIO-004`、`PND-AUDIO-017` |
| 待确认 | 本表未收录的术语请在此登记，不要猜 | — |
