package com.xiaota.engine.api

/**
 * 声学引擎对外接口（docs/引擎契约_v1.md v1.1，API_VERSION = 2）。
 *
 * 设计约定：
 *  - 引擎只做“把 PCM 变成 12ch 3DA / 2ch 立体声 + 调音/计量/诊断”；
 *  - 播放核心（Media3 ExoPlayer 实例、音源 Provider、队列、歌词）由 App 线持有；
 *  - App 侧通过 Media3 AudioSink（Android 模块的 AvtrAudioSinkFactory）接播放器，
 *    也可直接用本接口做测量、自检与独立推流；
 *  - 所有方法线程安全约定见契约 §6：控制方法可在主线程调用，音频线程不加锁、不分配。
 *
 * v1.1 向后兼容增补：新增 [EngineCallbacks] 与 [setCallbacks]（接口带默认空实现），
 * v1 的既有实现（如 UI 线的 FakeEngine）无需改动即可继续编译；未注册回调时仍可轮询 [status]。
 */
interface AudioEngine {
    val apiVersion: Int get() = EngineSpec.API_VERSION

    /**
     * 打开引擎并绑定输出路由。返回 true 表示指定路由就绪；
     * 指定 THREE_DA_12CH 但设备不存在/建轨失败时返回 false（调用方决定是否回退 STEREO_2CH）。
     */
    fun open(route: OutputRoute, sampleRate: Int = EngineSpec.SAMPLE_RATE): Boolean

    /** 关闭输出与资源；可再次 open。 */
    fun close()

    /** 切换路由偏好；AUTO 下 3DA 本次失败会锁定到 2ch 直到下次进程启动。 */
    fun setRoutingMode(mode: RoutingMode)

    /** 原子应用一组调音预设，跑三道守卫并在超限时回缩；返回最终守卫报告。 */
    fun applyPreset(preset: TuningPreset): GuardReport

    /** 主音量 0f..1f（数字衰减；3DA 的 AudioTrack volume 必须保持 1.0）。 */
    fun setMasterVolume(volume: Float)

    /** 与原厂 DSP 的关系模式；默认 [EngineMode.HYBRID]（启动 pin 原厂后级 + 快照/恢复）。 */
    fun setEngineMode(mode: EngineMode)

    /**
     * 注册/替换事件回调；传 null 注销（v1.1 新增）。
     *
     * 默认空实现用于保持向后兼容：v1 的既有实现不覆盖也不影响编译，只是不触发回调。
     * 回调在播放线程触发，实现里不要做重活（见契约 §6）。
     */
    fun setCallbacks(callbacks: EngineCallbacks?) {}

    /** 读取当前状态快照（轮询安全）。 */
    fun status(): EngineStatus

    /** 读取当前计量快照（轮询安全）。 */
    fun meter(): MeterSnapshot

    /** 启动自检：连续写 150 包 + 路由/包计数/underrun 结果（仅驻车调用）。 */
    fun selfTest(): SelfTestReport

    /** 导出脱敏诊断 JSON（不含路径、账号、token）。 */
    fun diagnosticsJson(): String
}

/**
 * 引擎事件回调（契约 §6，v1.1 新增）。方法均为空实现，调用方只覆写关心的回调。
 * 回调在播放线程触发，不要在里面做重活；异常不得影响引擎输出。
 */
interface EngineCallbacks {
    /** 输出路由变化（open / close / 自动回退 / 手动切换）后触发，携带最新状态快照。 */
    fun onRouteChanged(status: EngineStatus) {}

    /**
     * 运行期 3DA 失败并自动回退到 2ch 后触发。
     * [positionUs] 为失败时的播放位置（微秒），供 App 侧 ExoPlayer `seekTo` 重新同步。
     */
    fun onFallbackResync(positionUs: Long) {}
}
