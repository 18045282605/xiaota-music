package com.xiaota.ui.design

/**
 * 行车 / 驻车两态。真实车速/挡位信号接入前由壳层手动切换（顶栏与播放页各有一个入口）。
 * 降级规则（M2.2）：
 * - 进入行车态默认关玻璃（[GlassLevel.Off]），并强制关闭模糊/光晕（见 [glassSpec]）；
 * - 行车态重动效时长归零（见 [MotionSpec.effectiveDuration]），禁用横滑切换面板/分页；
 * - 调音工作台自检与深度编辑、页面滚动动效同步降级。
 */
enum class DriveMode {
    Parking,
    Driving,
}
