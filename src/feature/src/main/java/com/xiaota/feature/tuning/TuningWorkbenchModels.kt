package com.xiaota.feature.tuning

import com.xiaota.core.tuning.MeasurementParseResult

/** 测量文件导入的界面状态：选择文件 →（stub）解析 → 预览或失败原因。 */
data class MeasurementImportUiState(
    val fileName: String? = null,
    val loading: Boolean = false,
    val result: MeasurementParseResult? = null,
)
