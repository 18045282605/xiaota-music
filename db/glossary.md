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
| 云屿 | 被测音乐 App（`com.cloudisle.music`），484 / 485 / 486 / 487 / 488 为 versionCode | `MEA-20261220-01`、`MEA-20261220-03` |
| LUFS / TP | 响度 / 真峰值读数 | `MEA-20261220-01` |
| DSP 引擎 | 项目音频处理内核（`avgBlock` / `rt` 倍数等性能指标） | `MEA-20261220-01` |
| 3DA16 | 3DA 16-bit 输出格式（HAL format 0x3d000001 / AudioTrack ENC=1001） | `VEH-AUDIO-001` |
| HYBRID / FACTORY_IN_CHAIN | 原厂 DSP 叠加口径：原厂 9 段 EQ b0–b7 与声场确实作用在 3DA 后级 → 启动 pin 后级 + 退出恢复快照 | `CON-AUDIO-004` |
| 原厂 pin / 快照 / 恢复 | 引擎启动时显式写 9 段全 0 + 写定 surround 并读回、记录其余开关；退出/崩溃恢复原厂快照 | `CON-AUDIO-004`、`PND-AUDIO-014` |
| 声场（surround） | 原厂 `setSurroundMode(1/2/3/5/7)`；s1/s3/s5/s7 有 2–5 dB 级频响染色 | `MEA-20261220-02`、`CON-AUDIO-017` |
| P0 #1 | 12 路短音定位 + 12 路→25 喇叭 physical 映射（未做） | `PND-AUDIO-004` |
| P0 #2 | 12-19 原厂叠加五态录音（写 0 无变化，结论已撤回） | `MEA-20261219-01`、`CON-AUDIO-004` |
| P0 #2b | 原厂 surround 复测（s1/s2/s3/s5/s7 各 2–3 次重复，未做） | `PND-AUDIO-005` |
| G0 / G1 / G2 / G3 | AURORA-06 线 full2 四组实验：原厂快照 vs flat / 声场模式 / 9 段 EQ ±3 dB / 四开关 0↔1 | `MEA-20261220-02` |
| U7 Pro | Loostone PureMic U7Pro-K 测量麦（WASAPI 48k，中心耳位） | `MEA-20261219-02` |
| provisional 延时表 | 由 U7 Pro 中心耳位基线换算的初版 layout（physical 全 TBD）——只做解析器测试输入，不做调音值 | `PND-AUDIO-004`、`CON-AUDIO-012` |
| ESS / chirp 标记 | 指数正弦扫频 20–20k T=6s amp=24000，前后 0.5 s 200–8k chirp 用于对齐 / 漂移估计 | `MEA-20261219-01` |
| 12→25 映射 | 3DA 12 个逻辑通道到车上 25 只喇叭的物理对应（未做） | `PND-AUDIO-004` |
| 听感 / 回采 | 人耳听辨与麦克风回采（12 通道逐通道回采、上混 A/B 等真车听感项） | `PND-AUDIO-002`、`PND-AUDIO-007` |
| com.probe.meas / phonerec / audiosdk / p22 | 测量探针 APK：12ch 3DA 扫频播放 / 座舱录音 / 原厂 SDK 控制 / AURORA-06 线 full2 探针 | `MEA-20261219-01`、`MEA-20261220-02` |
| Q000 | QQ 旧「臻品全景声」：2ch/44.1k/16bit 双耳化成品，不是多声道 | `CON-AUDIO-025` |
| Q001 | QQ「臻品全景声 5.1」：真 5.1 FLAC（6ch/44.1k/16bit），当前首选真多声道源 | `CON-AUDIO-025` |
| Q003 | QQ「臻品全景声 7.1.4」：12ch Ogg Vorbis 但实测仅 9 个独立通道（5.1+三对重复/派生），非真 7.1.4 | `CON-AUDIO-024` |
| Q005 | QQ「臻品全景声 4.0」：Ogg，当前测试曲 404/104003 未取到，真伪待验 | `PND-AUDIO-040` |
| Audio Vivid / 菁彩声 | 网易云/鸿蒙系空间音频封装；能否拿到原始多声道或对象流未验 | `PND-AUDIO-038` |
| 待确认 | 本表未收录的术语请在此登记，不要猜 | — |
