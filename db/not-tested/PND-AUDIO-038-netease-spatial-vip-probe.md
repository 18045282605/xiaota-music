---
id: PND-AUDIO-038
title: 网易云 臻音全景声7.1.4 / 沉浸环绕5.1 真会员实取核验
type: pending
status: not_tested
confidence: high
date: 2026-12-20
updated: 2026-12-20
vehicle: none
tags: [audio, netease, spatial, source, pending]
source: 对话 2026-12-20 小塔音乐引擎；CON-AUDIO-009
evidence: []
related: [CON-AUDIO-009, PND-AUDIO-041]
owner: 引擎线 / 云屿播放线
---

# 网易云空间音质核验

- **目标**：用真正有黑胶/SVIP 权益的账号实测 `vivid`（臻音全景声 Audio Vivid 7.1.4）与 `sky`（沉浸环绕 5.1）真实返回流；取 30 s 解码后分析容器、声道数、独立通道、L/R 相关，确认是原始多声道/对象元数据，还是 App 侧双耳成品/降级。
- **当前状态**：not_tested。历史账号 `vipType=0`，选 `vivid` 被服务端降为 exhigh 320k mp3；真会员容器/解码未验。
- **前置条件 / 阻塞**：有会员账号的登录态；可抓 30 s 样本并解码分析；网易云是否向第三方接口开放多声道/对象流未知。
- **验收标准**：至少 2 首歌、2 个空间档位各落一条 MEA + CON；明确是“真离散/对象”“App 双耳成品”或“服务端降级”三者之一。