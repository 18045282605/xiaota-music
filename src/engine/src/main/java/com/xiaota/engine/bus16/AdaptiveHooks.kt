package com.xiaota.engine.bus16

/**
 * 7.5 自适应功能钩子：车速/路噪/降噪/对话模式先只留接口，默认全部关闭。
 * 任何占麦功能必须通过音频焦点与隐私/资源验证后才能启用。
 */
interface SpeedNoiseProvider {
    /** 当前车速（km/h）；无稳定信号时返回 null。 */
    fun currentSpeedKph(): Float?

    /** 当前路噪估计（dB）；无稳定信号时返回 null。 */
    fun currentRoadNoiseDb(): Float?
}

interface CallStateHook {
    /** 通话态变化钩子；真车数据未验证前只做接口与测试钩子，不承诺自动恢复可靠。 */
    fun onCallStateChanged(inCall: Boolean)
}

/**
 * 自适应功能门控：默认全部关闭；即使配置打开，也需要提供者信号有效且通过隐私验证。
 */
class AdaptiveHookController(private val config: AdaptiveHooksConfig = AdaptiveHooksConfig()) {
    private var speedProvider: SpeedNoiseProvider? = null
    private var callHook: CallStateHook? = null

    fun attachSpeedNoiseProvider(provider: SpeedNoiseProvider?) {
        speedProvider = provider
    }

    fun attachCallStateHook(hook: CallStateHook?) {
        callHook = hook
    }

    val speedCompensationActive: Boolean
        get() = config.speedCompensationEnabled && speedProvider?.currentSpeedKph() != null

    val roadNoiseCompensationActive: Boolean
        get() = config.roadNoiseCompensationEnabled && speedProvider?.currentRoadNoiseDb() != null

    val noiseReductionActive: Boolean
        get() = config.noiseReductionEnabled && config.micPrivacyVerified

    val conversationModeActive: Boolean
        get() = config.conversationModeEnabled && config.micPrivacyVerified

    fun notifyCallState(inCall: Boolean) {
        callHook?.onCallStateChanged(inCall)
    }
}
