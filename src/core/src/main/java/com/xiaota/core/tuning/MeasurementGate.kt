package com.xiaota.core.tuning

import java.time.LocalDate
import java.time.format.DateTimeParseException
import kotlin.math.abs

/** 门禁状态（协议 §2.8 状态机简化：G1–G3 软件判定；G4–G7 手动/不可用）。 */
enum class GateStatus { PASS, FAIL, PROVISIONAL, NOT_AVAILABLE }

/** 门禁输入：G1–G3 软件判定字段 + G5/G6 手动录入 + G7 手动确认（协议裁决口径）。 */
data class GateInput(
    /** G1：关信号 3s 静默 RMS dBFS（默认通过示例；阈值 v1 建议值，待验）。 */
    val noiseFloorDbfs: Double = -58.0,
    /** G2：同位置粉噪信号 RMS dBFS；SNR = pinkRms - noiseFloor。 */
    val pinkRmsDbfs: Double = -24.0,
    /** G3：采集波形峰值 dBFS。 */
    val peakDbfs: Double = -3.0,
    /** G5：1kHz 校验音回读偏差 dB（手动录入；null = 未录入 provisional）。 */
    val g5DeviationDb: Double? = null,
    /** G6：同条件同位置 3 次重复性最大偏差 dB（手动录入；null = 未录入 provisional）。 */
    val g6RepeatabilityDb: Double? = null,
    /** G7：原厂态手动确认（读回接口不可用，仅记录；不阻塞导出）。 */
    val factoryConfirmed: Boolean = false,
)

val GateInput.snrDb: Double get() = pinkRmsDbfs - noiseFloorDbfs

data class GateCheck(
    val id: String,
    val label: String,
    val status: GateStatus,
    val critical: Boolean,
    val detail: String,
    val threshold: String? = null,
    /** 协议红线：v1 建议阈值均待验。 */
    val thresholdUnverified: Boolean = true,
    /** G4–G7 为手动录入/不可用，标 provisional。 */
    val provisional: Boolean = false,
) {
    val passed: Boolean get() = status == GateStatus.PASS
    val failed: Boolean get() = status == GateStatus.FAIL
    val statusLabel: String
        get() = when (status) {
            GateStatus.PASS -> if (provisional) "PASS（provisional）" else "PASS"
            GateStatus.FAIL -> if (provisional) "FAIL（provisional）" else "FAIL"
            GateStatus.PROVISIONAL -> "PROVISIONAL"
            GateStatus.NOT_AVAILABLE -> "NOT_AVAILABLE/provisional"
        }
}

data class MeasurementGateResult(
    val checks: List<GateCheck>,
    /** G1/G2/G3 全部 PASS（任一不过本组作废）。 */
    val criticalPassed: Boolean,
    /** 本组作废：G1/G2/G3 任一不过。 */
    val voided: Boolean,
    /** 作废时为 null；否则为 provisional 结论（永不为 verified/GO）。 */
    val conclusion: String?,
    val conclusionStatus: String,
    val conclusionBlockedReason: String?,
    /** 缺少真实声卡/真机采集证据，恒为 false。 */
    val verified: Boolean = false,
) {
    val failedChecks: List<GateCheck> get() = checks.filter { it.failed }
    val criticalChecks: List<GateCheck> get() = checks.filter { it.critical }
    val summary: String
        get() = if (voided) {
            "本组作废（${failedChecks.joinToString("、") { it.label }} 未通过）"
        } else {
            "G1–G3 通过 · 整体 provisional（G4–G7 手动/不可用，待验）"
        }
}

/**
 * 协议 §2 门禁（按 owner 裁决收口）：
 * - G1–G3 软件判定，G1/G2/G3 任一不过本组作废（不给结论）；
 * - G4–G6 手动录入/证据，标 provisional（不阻塞导出，记录在报告）；
 * - G7 原厂态读回不可用，只做手动确认并标 NOT_AVAILABLE/provisional，不阻塞导出；
 * - 任何阈值均为 v1 建议值（待验），报告强制 verified=false。
 */
object MeasurementGate {
    const val G1_MAX_NOISE_FLOOR_DBFS = -55.0
    const val G2_MIN_SNR_DB = 30.0
    const val G3_MAX_PEAK_DBFS = -0.3
    const val G4_MAX_CAL_AGE_MONTHS = 12L
    const val G5_MAX_DEVIATION_DB = 1.0
    const val G6_MAX_REPEATABILITY_DB = 1.5
    const val CUSTOMIZE_BASELINE = "surround/EQ = [2,1,2,4,1,4,6,5,3]"

    const val PROVISIONAL_CONCLUSION =
        "provisional：G1–G3 通过；G4–G7 为手动录入或不可用（待验），且缺少真实声卡/真机采集证据，结论未验证，仅作流程记录"

    fun evaluate(
        input: GateInput,
        calibration: CurveProfile?,
        today: LocalDate = LocalDate.now(),
    ): MeasurementGateResult {
        val snr = input.snrDb
        val g1 = GateCheck(
            id = "G1",
            label = "G1 本底噪声",
            status = if (input.noiseFloorDbfs <= G1_MAX_NOISE_FLOOR_DBFS) GateStatus.PASS else GateStatus.FAIL,
            critical = true,
            detail = "本底 %.1f dBFS（要求 ≤ %.0f dBFS）".format(input.noiseFloorDbfs, G1_MAX_NOISE_FLOOR_DBFS),
            threshold = "≤ %.0f dBFS（v1 建议值，待验）".format(G1_MAX_NOISE_FLOOR_DBFS),
        )
        val g2 = GateCheck(
            id = "G2",
            label = "G2 SNR",
            status = if (snr >= G2_MIN_SNR_DB) GateStatus.PASS else GateStatus.FAIL,
            critical = true,
            detail = "SNR %.1f dB（粉噪 %.1f − 本底 %.1f）".format(snr, input.pinkRmsDbfs, input.noiseFloorDbfs),
            threshold = "≥ %.0f dB（v1 建议值，待验）".format(G2_MIN_SNR_DB),
        )
        val g3 = GateCheck(
            id = "G3",
            label = "G3 削波",
            status = if (input.peakDbfs < G3_MAX_PEAK_DBFS) GateStatus.PASS else GateStatus.FAIL,
            critical = true,
            detail = "采集峰值 %.2f dBFS（要求 < %.1f dBFS）".format(input.peakDbfs, G3_MAX_PEAK_DBFS),
            threshold = "< %.1f dBFS（v1 建议值，待验）".format(G3_MAX_PEAK_DBFS),
        )

        // G4：有校准元数据 cal_date 用证书日期判 12 个月；缺失不拒收，标 uncalibrated/provisional
        val calDateRaw = calibration?.metadata?.calDate?.trim().orEmpty()
        val g4 = if (calDateRaw.isEmpty()) {
            GateCheck(
                id = "G4",
                label = "G4 麦克风校准有效期",
                status = GateStatus.PROVISIONAL,
                critical = false,
                detail = "未提供校准元数据/cal_date：uncalibrated/provisional（待验，不阻塞导出）",
                threshold = "校准证书 ≤ 12 个月（v1 建议值，待验）",
                provisional = true,
            )
        } else {
            val parsed = try {
                LocalDate.parse(calDateRaw)
            } catch (_: DateTimeParseException) {
                null
            }
            when {
                parsed == null -> GateCheck(
                    id = "G4",
                    label = "G4 麦克风校准有效期",
                    status = GateStatus.PROVISIONAL,
                    critical = false,
                    detail = "cal_date 无法解析：`$calDateRaw`（uncalibrated/provisional，待验）",
                    threshold = "校准证书 ≤ 12 个月（v1 建议值，待验）",
                    provisional = true,
                )
                today.isAfter(parsed.plusMonths(G4_MAX_CAL_AGE_MONTHS)) -> GateCheck(
                    id = "G4",
                    label = "G4 麦克风校准有效期",
                    status = GateStatus.FAIL,
                    critical = false,
                    detail = "证书日期 $calDateRaw 已超过 12 个月（provisional 记录，不阻塞导出）",
                    threshold = "校准证书 ≤ 12 个月（v1 建议值，待验）",
                    provisional = true,
                )
                else -> GateCheck(
                    id = "G4",
                    label = "G4 麦克风校准有效期",
                    status = GateStatus.PASS,
                    critical = false,
                    detail = "证书日期 $calDateRaw 在 12 个月内（provisional 手动元数据，待验）",
                    threshold = "校准证书 ≤ 12 个月（v1 建议值，待验）",
                    provisional = true,
                )
            }
        }

        val g5 = if (input.g5DeviationDb == null) {
            GateCheck(
                id = "G5",
                label = "G5 麦克风校准偏差",
                status = GateStatus.PROVISIONAL,
                critical = false,
                detail = "未手动录入 1kHz 校验音回读偏差：provisional（待验，不阻塞导出）",
                threshold = "≤ ±%.1f dB（v1 建议值，待验）".format(G5_MAX_DEVIATION_DB),
                provisional = true,
            )
        } else {
            val ok = abs(input.g5DeviationDb) <= G5_MAX_DEVIATION_DB
            GateCheck(
                id = "G5",
                label = "G5 麦克风校准偏差",
                status = if (ok) GateStatus.PASS else GateStatus.FAIL,
                critical = false,
                detail = "1kHz 回读偏差 %.2f dB（手动录入，provisional）".format(input.g5DeviationDb),
                threshold = "≤ ±%.1f dB（v1 建议值，待验）".format(G5_MAX_DEVIATION_DB),
                provisional = true,
            )
        }

        val g6 = if (input.g6RepeatabilityDb == null) {
            GateCheck(
                id = "G6",
                label = "G6 重复性",
                status = GateStatus.PROVISIONAL,
                critical = false,
                detail = "未手动录入 3 次重复性最大偏差：provisional（待验，不阻塞导出）",
                threshold = "≤ ±%.1f dB / 1/3 倍频程（v1 建议值，待验）".format(G6_MAX_REPEATABILITY_DB),
                provisional = true,
            )
        } else {
            val ok = abs(input.g6RepeatabilityDb) <= G6_MAX_REPEATABILITY_DB
            GateCheck(
                id = "G6",
                label = "G6 重复性",
                status = if (ok) GateStatus.PASS else GateStatus.FAIL,
                critical = false,
                detail = "3 次最大偏差 %.2f dB（手动录入，provisional）".format(input.g6RepeatabilityDb),
                threshold = "≤ ±%.1f dB / 1/3 倍频程（v1 建议值，待验）".format(G6_MAX_REPEATABILITY_DB),
                provisional = true,
            )
        }

        val g7 = GateCheck(
            id = "G7",
            label = "G7 原厂态确认",
            status = GateStatus.NOT_AVAILABLE,
            critical = false,
            detail = if (input.factoryConfirmed) {
                "原厂态读回不可用（引擎未暴露 surround/9 段读回），仅手动确认：已确认；NOT_AVAILABLE/provisional"
            } else {
                "原厂态读回不可用（引擎未暴露 surround/9 段读回），仅手动确认：未确认；NOT_AVAILABLE/provisional"
            },
            threshold = "CUSTOMIZE 真基线 $CUSTOMIZE_BASELINE（待验）",
            provisional = true,
        )

        val checks = listOf(g1, g2, g3, g4, g5, g6, g7)
        val criticalPassed = listOf(g1, g2, g3).all { it.passed }
        val failedCritical = listOf(g1, g2, g3).filter { !it.passed }
        return MeasurementGateResult(
            checks = checks,
            criticalPassed = criticalPassed,
            voided = !criticalPassed,
            conclusion = if (criticalPassed) PROVISIONAL_CONCLUSION else null,
            conclusionStatus = if (criticalPassed) "PROVISIONAL" else "VOID",
            conclusionBlockedReason = if (criticalPassed) {
                null
            } else {
                "本组作废：${failedCritical.joinToString("、") { it.label }} 未通过（G1/G2/G3 任一不过本组作废）"
            },
            verified = false,
        )
    }
}
