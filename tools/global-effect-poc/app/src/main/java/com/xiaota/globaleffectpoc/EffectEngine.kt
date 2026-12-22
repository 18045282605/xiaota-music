package com.xiaota.globaleffectpoc

import android.media.audiofx.AudioEffect
import android.media.audiofx.Equalizer
import java.util.UUID

/**
 * 对 android.media.audiofx.Equalizer / AudioEffect 的薄封装。
 *
 * 约定：本类实例只允许在单线程执行器上串行访问（见 MainActivity.worker）。
 * 所有失败都用异常类名 + message 记录，不吞掉，便于现场定位系统差异。
 */
class EffectEngine {

    class Slot(val role: String) {
        var eq: Equalizer? = null
        var sessionId: Int = -1
        var effectId: Int = -1
        var bandCount: Int = 0
        var minMb: Short = 0
        var maxMb: Short = 0
        var centerFreqHz: IntArray = IntArray(0)
        var presetNames: List<String> = emptyList()

        val attached: Boolean get() = eq != null
    }

    /** 全局目标：session 0 或手动输入的 session。 */
    val primary = Slot("全局")

    /** 对照组：仅挂到本 App 测试音 AudioTrack 的 session。 */
    val control = Slot("对照")

    val attachedSlots: List<Slot> get() = listOf(primary, control).filter { it.attached }

    data class AttachOutcome(
        val ok: Boolean,
        val sessionId: Int,
        val elapsedMs: Double,
        val errorClass: String? = null,
        val errorMessage: String? = null,
        val effectId: Int = -1,
        val bandCount: Int = 0,
        val minMb: Int = 0,
        val maxMb: Int = 0,
        val presetCount: Int = 0,
        val hasControl: Boolean = false,
        val enabled: Boolean = false,
    )

    data class OpOutcome(
        val role: String,
        val ok: Boolean,
        val returnCode: Int? = null,
        val error: String? = null,
        val elapsedMs: Double = 0.0,
        val enabled: Boolean? = null,
        val hasControl: Boolean? = null,
        val requestedMb: Int? = null,
        val readbackMb: Int? = null,
    )

    data class SessionProbe(
        val sessionId: Int,
        val ok: Boolean,
        val elapsedMs: Double,
        val errorClass: String? = null,
        val errorMessage: String? = null,
        val effectId: Int = -1,
    )

    data class SlotState(
        val role: String,
        val attached: Boolean,
        val sessionId: Int,
        val effectId: Int,
        val enabled: Boolean,
        val hasControl: Boolean,
        val bandCount: Int,
        val minMb: Int,
        val maxMb: Int,
        val centerFreqHz: List<Int>,
        val presetNames: List<String>,
        val bandLevelsMb: List<Int>,
    )

    data class DescriptorInfo(
        val name: String,
        val type: String,
        val typeUuid: String,
        val uuid: String,
        val implementor: String,
        val connectMode: String,
    )

    fun attach(slot: Slot, sessionId: Int): AttachOutcome {
        release(slot)
        val t0 = System.nanoTime()
        val eq = try {
            Equalizer(0, sessionId)
        } catch (t: Throwable) {
            return AttachOutcome(
                ok = false,
                sessionId = sessionId,
                elapsedMs = elapsedMsSince(t0),
                errorClass = t.javaClass.name,
                errorMessage = t.message ?: "(no message)",
            )
        }

        var paramsError: String? = null
        var bands = 0
        var minMb = 0
        var maxMb = 0
        var freqs = IntArray(0)
        var presets: List<String> = emptyList()
        try {
            bands = eq.numberOfBands.toInt()
            val range = eq.bandLevelRange
            if (range != null && range.size >= 2) {
                minMb = range[0].toInt()
                maxMb = range[1].toInt()
            }
            freqs = IntArray(bands) { i -> eq.getCenterFreq(i.toShort()) / 1000 }
            val presetCount = eq.numberOfPresets.toInt()
            presets = (0 until presetCount).map { i -> eq.getPresetName(i.toShort()) ?: "" }
        } catch (t: Throwable) {
            paramsError = "${t.javaClass.name}: ${t.message}"
        }

        val effectId = try { eq.id } catch (_: Throwable) { -1 }
        val hasControl = try { eq.hasControl() } catch (_: Throwable) { false }
        val enabled = try { eq.enabled } catch (_: Throwable) { false }

        slot.eq = eq
        slot.sessionId = sessionId
        slot.effectId = effectId
        slot.bandCount = bands
        slot.minMb = minMb.toShort()
        slot.maxMb = maxMb.toShort()
        slot.centerFreqHz = freqs
        slot.presetNames = presets

        return AttachOutcome(
            ok = true,
            sessionId = sessionId,
            elapsedMs = elapsedMsSince(t0),
            errorClass = if (paramsError != null) "PARAM_READ" else null,
            errorMessage = paramsError,
            effectId = effectId,
            bandCount = bands,
            minMb = minMb,
            maxMb = maxMb,
            presetCount = presets.size,
            hasControl = hasControl,
            enabled = enabled,
        )
    }

    fun release(slot: Slot): Double {
        val eq = slot.eq ?: return 0.0
        val t0 = System.nanoTime()
        try {
            eq.release()
        } catch (_: Throwable) {
        }
        slot.eq = null
        slot.sessionId = -1
        slot.effectId = -1
        slot.bandCount = 0
        slot.minMb = 0
        slot.maxMb = 0
        slot.centerFreqHz = IntArray(0)
        slot.presetNames = emptyList()
        return elapsedMsSince(t0)
    }

    fun setEnabled(slot: Slot, enabled: Boolean): OpOutcome {
        val eq = slot.eq ?: return OpOutcome(slot.role, ok = false, error = "未挂载")
        val t0 = System.nanoTime()
        return try {
            val code = eq.setEnabled(enabled)
            val elapsed = elapsedMsSince(t0)
            val readback = try { eq.enabled } catch (_: Throwable) { null }
            val hasCtrl = try { eq.hasControl() } catch (_: Throwable) { null }
            OpOutcome(
                role = slot.role,
                ok = code == AudioEffect.SUCCESS,
                returnCode = code,
                elapsedMs = elapsed,
                enabled = readback,
                hasControl = hasCtrl,
            )
        } catch (t: Throwable) {
            OpOutcome(
                role = slot.role,
                ok = false,
                error = "${t.javaClass.name}: ${t.message}",
                elapsedMs = elapsedMsSince(t0),
            )
        }
    }

    fun setBandLevel(slot: Slot, band: Short, levelMb: Short): OpOutcome {
        val eq = slot.eq ?: return OpOutcome(slot.role, ok = false, error = "未挂载")
        val clamped = levelMb.toInt().coerceIn(slot.minMb.toInt(), slot.maxMb.toInt()).toShort()
        val t0 = System.nanoTime()
        return try {
            eq.setBandLevel(band, clamped)
            val elapsed = elapsedMsSince(t0)
            val readback = try { eq.getBandLevel(band).toInt() } catch (_: Throwable) { null }
            OpOutcome(
                role = slot.role,
                ok = true,
                elapsedMs = elapsed,
                requestedMb = clamped.toInt(),
                readbackMb = readback,
            )
        } catch (t: Throwable) {
            OpOutcome(
                role = slot.role,
                ok = false,
                error = "${t.javaClass.name}: ${t.message}",
                elapsedMs = elapsedMsSince(t0),
                requestedMb = clamped.toInt(),
            )
        }
    }

    fun usePreset(slot: Slot, presetIndex: Short): OpOutcome {
        val eq = slot.eq ?: return OpOutcome(slot.role, ok = false, error = "未挂载")
        val t0 = System.nanoTime()
        return try {
            eq.usePreset(presetIndex)
            OpOutcome(role = slot.role, ok = true, elapsedMs = elapsedMsSince(t0))
        } catch (t: Throwable) {
            OpOutcome(
                role = slot.role,
                ok = false,
                error = "${t.javaClass.name}: ${t.message}",
                elapsedMs = elapsedMsSince(t0),
            )
        }
    }

    fun snapshot(slot: Slot): SlotState {
        val eq = slot.eq
        if (eq == null) {
            return SlotState(
                role = slot.role,
                attached = false,
                sessionId = -1,
                effectId = -1,
                enabled = false,
                hasControl = false,
                bandCount = 0,
                minMb = 0,
                maxMb = 0,
                centerFreqHz = emptyList(),
                presetNames = emptyList(),
                bandLevelsMb = emptyList(),
            )
        }
        val enabled = try { eq.enabled } catch (_: Throwable) { false }
        val hasCtrl = try { eq.hasControl() } catch (_: Throwable) { false }
        val levels = (0 until slot.bandCount).map { b ->
            try { eq.getBandLevel(b.toShort()).toInt() } catch (_: Throwable) { Int.MIN_VALUE }
        }
        return SlotState(
            role = slot.role,
            attached = true,
            sessionId = slot.sessionId,
            effectId = slot.effectId,
            enabled = enabled,
            hasControl = hasCtrl,
            bandCount = slot.bandCount,
            minMb = slot.minMb.toInt(),
            maxMb = slot.maxMb.toInt(),
            centerFreqHz = slot.centerFreqHz.toList(),
            presetNames = slot.presetNames,
            bandLevelsMb = levels,
        )
    }

    /** 仅探测：尝试构造 Equalizer 后立即释放，不改变当前已挂载实例。 */
    fun probeSession(sessionId: Int): SessionProbe {
        val t0 = System.nanoTime()
        return try {
            val eq = Equalizer(0, sessionId)
            val elapsed = elapsedMsSince(t0)
            val id = try { eq.id } catch (_: Throwable) { -1 }
            try { eq.release() } catch (_: Throwable) {
            }
            SessionProbe(sessionId, ok = true, elapsedMs = elapsed, effectId = id)
        } catch (t: Throwable) {
            SessionProbe(
                sessionId = sessionId,
                ok = false,
                elapsedMs = elapsedMsSince(t0),
                errorClass = t.javaClass.name,
                errorMessage = t.message ?: "(no message)",
            )
        }
    }

    fun queryEffects(): List<DescriptorInfo> {
        val arr = AudioEffect.queryEffects() ?: return emptyList()
        return arr.map { d ->
            val typeUuid = d.type
            DescriptorInfo(
                name = d.name ?: "",
                type = describeType(typeUuid),
                typeUuid = typeUuid?.toString() ?: "null",
                uuid = d.uuid?.toString() ?: "null",
                implementor = d.implementor ?: "",
                connectMode = d.connectMode ?: "",
            )
        }
    }

    private fun describeType(uuid: UUID?): String = when (uuid) {
        AudioEffect.EFFECT_TYPE_EQUALIZER -> "Equalizer"
        AudioEffect.EFFECT_TYPE_BASS_BOOST -> "BassBoost"
        AudioEffect.EFFECT_TYPE_VIRTUALIZER -> "Virtualizer"
        AudioEffect.EFFECT_TYPE_PRESET_REVERB -> "PresetReverb"
        AudioEffect.EFFECT_TYPE_ENV_REVERB -> "EnvironmentalReverb"
        AudioEffect.EFFECT_TYPE_LOUDNESS_ENHANCER -> "LoudnessEnhancer"
        AudioEffect.EFFECT_TYPE_AGC -> "AGC"
        AudioEffect.EFFECT_TYPE_AEC -> "AEC"
        AudioEffect.EFFECT_TYPE_NS -> "NS"
        else -> uuid?.toString() ?: "null"
    }

    private fun elapsedMsSince(t0: Long): Double = (System.nanoTime() - t0) / 1e6

    companion object {
        fun effectCodeName(code: Int?): String = when (code) {
            null -> "-"
            AudioEffect.SUCCESS -> "SUCCESS(${AudioEffect.SUCCESS})"
            AudioEffect.ERROR -> "ERROR(${AudioEffect.ERROR})"
            AudioEffect.ERROR_BAD_VALUE -> "ERROR_BAD_VALUE(${AudioEffect.ERROR_BAD_VALUE})"
            AudioEffect.ERROR_INVALID_OPERATION -> "ERROR_INVALID_OPERATION(${AudioEffect.ERROR_INVALID_OPERATION})"
            AudioEffect.ERROR_NO_INIT -> "ERROR_NO_INIT(${AudioEffect.ERROR_NO_INIT})"
            AudioEffect.ERROR_NO_MEMORY -> "ERROR_NO_MEMORY(${AudioEffect.ERROR_NO_MEMORY})"
            AudioEffect.ERROR_DEAD_OBJECT -> "ERROR_DEAD_OBJECT(${AudioEffect.ERROR_DEAD_OBJECT})"
            AudioEffect.ALREADY_EXISTS -> "ALREADY_EXISTS(${AudioEffect.ALREADY_EXISTS})"
            else -> "UNKNOWN($code)"
        }
    }
}
