---
id: CON-AUDIO-015
title: 原厂声场 s1/s3/s5/s7 频响指纹仅 full2 单轮，未复测
type: conclusion
status: unverified
confidence: medium
date: 2026-12-20
updated: 2026-12-20
vehicle: R3258H241597
tags: [audio, surround, oem-dsp, unverified]
source: aurora06/docs/factory_dsp_overlay.md；交接回复_云屿调音_给AURORA06_20261220.md
evidence: ["外部: aurora06/docs/factory_dsp_overlay.md (G1)", "外部: measurements/from_cloudisle/p0_2_eq_overlay_results.json (v2)"]
related: [CON-AUDIO-004, MEA-20261220-02, MEA-20261219-01, PND-AUDIO-005]
owner: 测量线
---

# 未验证结论

- full2 G1 给出声场指纹：s1 400/500 +2.1 dB；s3 400/500 +2.6/+2.3、630–1k −1.3、3.15–8k −1；s5 40–100 +2.7~+4.2、3.15/4k +5.0；s7 160–250 −3.8~−4.9、3.15–8k −2~−5.8
- 但只有**单轮**（每项 2 次平均），未做重复测量；我方 12-19 P0 #2 v2（surround=1 vs v0：+0.89 dB、max +3.0@500、dtau −0.58 ms）方向与 s1 一致但被整条录音 1.1–2.8 dB 慢漂移污染、未钉死
- → 当前指纹可作参考基线，**不可当定值**；调音前必须显式写定 surround + 读回；P0 #2b（s1/s2/s3/s5/s7 各 2–3 次重复、交替顺序、手机同位置）未做 → PND-AUDIO-005；钉死前先冻结现场原厂状态 s2
