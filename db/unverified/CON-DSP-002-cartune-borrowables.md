---
id: CON-DSP-002
title: CarTune v2.3.1 可借鉴项（测量/校准/护栏/交互/架构）
type: conclusion
status: unverified
confidence: medium
date: 2026-12-21
updated: 2026-12-21
vehicle: none
tags: [cartune, measurement, calibration, tuning, reference]
source: 附件 车调助手CarTune_v2.3.1_逆向拆解与技术补课总结.zip（静态逆向报告，分析日期 2026-12-20）
evidence: ["外部附件: 车调助手CarTune_v2.3.1_逆向拆解与技术补课总结.zip（未入库；仅提炼设计/技术事实，不含源码/资源/素材）"]
related: [CON-DSP-003, CON-DSP-004, PND-AUDIO-067, PND-AUDIO-068, PND-AUDIO-070]
owner: DSP 算法工程师 / 引擎线
---

# 结论

CarTune 是离线声学测量 + 规则调音 + 多格式导出的垂直工具（13 通道、31 段 1/3 oct、5 轮闭环求解、约 53 个纯 Kotlin 领域类，领域核心不依赖 Android）。对 AURORA-06 **可借鉴的是测量流程、麦校准、护栏产品化、交互与“测量事实 → 方案 IR → 多导出器”架构**；报告未见其覆盖 3DA16 44,472 B 包、12ch/16 内部母线、SpatialRenderer/上混、原厂 SDK pin/restore、BS.1770-4 LUFS 与三道守卫，不能当运行时 DSP 参考。

## 可借鉴项（按落地价值）

| 项 | CarTune 做法（技术事实） | AURORA-06 用法 / 适配 |
|---|---|---|
| 测量流程 | 3 kHz/4 ms 三击同步；5 段电平 + 8 个 Chirp；Farina 对数扫频反卷积（IR/C50/H2/H3/THD）；互相关延时；SNR/时长/有效频带门禁 | 可作 0.2.3 测量门禁与实车验收流程候选；阈值须用 R597/实车标定，不照抄经验值 |
| 麦校准 | 导入 `.cal/.txt/.frd`，解析 Sens Factor、0°/90°，2 MB 上限；外部麦/声卡选择 | 与我们外部校准麦流程一致；接 PND-AUDIO-035，记录校准文件 sha256/provenance；不拷贝其内置麦补偿表 |
| 延时/极性/相位 | Chirp 互相关 + 抛物线亚样本；反相能量/首波/矢量相位多证据 | 仅作测量侧方法参考；需扣 3DA/SDK 固定链路延时，单次单阈值不得自动写 polarity |
| RTA/SPL | 31 段 1/3 oct 实时频谱、峰值保持、冻结叠图；SPL/Leq A/C/Z + Sens Factor | RTA 仅作显示与验收；SPL 与 BS.1770-4 LUFS 分账，禁止换算 |
| 护栏产品化 | 深谷不硬拉、PEQ/增益上限、峰值仿真与全通道回退、安全音量 clamp、防烧提示、听感免责声明 | 借“领域护栏产品化”思想；具体阈值/顺序以我们三道守卫与 limiter 为准（见 CON-DSP-003） |
| 架构 | 领域内核不依赖 Android；测量事实 → 方案 IR → 多 Exporter；SP+JSON 原子写、前向兼容 opt 读取 | 与仓库引擎/数据层方向一致；导出走结构化 IR，避免中文文案正则反解 |
| 交互 | 18 路由、宽屏 Rail、3 分钟向导、历史双记录叠图、通道档案、PDF/PNG 报告 | 借向导/RTA 叠图/通道图/历史对比/验收报告；A/B 旁通需我们自建；不借海报/评分/假二维码 |
| 工程取舍 | Compose 单 Activity、无网络/无业务 SDK、SAF/MediaStore/FileProvider、离线可用 | 离线/最小权限可取；无单测、无 ViewModel、44.1k/48k 双轨等反模式不取（见 CON-DSP-004） |

## 适用范围 / 边界

- 仅作设计与技术事实参考；不包含 CarTune 源码、APK、资源、图标、FLAC、品牌/车型预设文案；不得据本条目直接移植实现。
- 静态逆向未运行 APK；报告自述有 31 个类/方法反编译报错，测量精度/真机表现未验证；所有阈值视为经验值/待验证。
- 与 AURORA-06 12ch/16 母线、3DA16 44,472 B、10 段 CABIN10、三道守卫、BS.1770-4 的口径对照见 CON-DSP-003；不采纳清单见 CON-DSP-004。

## 未决 / 备注

- 报告文件未入库，sha256 待归档时补录；APK 指纹（36,847,103 B、versionName 2.3.1/15、自签名证书）仅来自报告元数据。
- 后续如采用某项方法，应按公开标准/论文 clean-room 重写并补单测（如 RBJ、Farina、BS.1770-4），不引用反编译代码。
