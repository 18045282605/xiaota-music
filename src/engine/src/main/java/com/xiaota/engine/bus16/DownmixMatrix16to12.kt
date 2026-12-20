package com.xiaota.engine.bus16

import java.util.concurrent.atomic.AtomicReference

/**
 * 16→12 混合矩阵：out12[j] = Σ(i=0..15) G[j][i] · in16[i]（主增益/限幅在后续末级处理）。
 *
 *  - 默认 G[j][j]=1（j=0..11），其余全 0；ch12–15 只有显式给系数才进入输出。
 *  - 参数热更新在 block 边界原子切换（控制线程预构建不可变快照，音频线程零分配、无锁）。
 *  - 单位阵走快速直通路径，逐位保持输入样本。
 */
class DownmixMatrix16to12 {
    private class MatrixData(
        val rows: Array<IntArray>,
        val coeffs: Array<FloatArray>,
        val identity: Boolean,
    )

    private var pending = AtomicReference<MatrixData?>(null)
    private var active = build(Bus16Config.defaultMatrix())

    /** 控制线程：校验并预构建 12×16 矩阵，下一 block 边界原子生效。 */
    fun configure(matrix: List<List<Double>>) {
        val data = build(matrix)
        pending.set(data)
    }

    /** 音频线程：在每个 block 开始处调用，原子切换到新矩阵。 */
    fun beginBlock() {
        val p = pending.get()
        if (p != null) {
            val next = pending.getAndSet(null)
            if (next != null) active = next
        }
    }

    fun process(src: AudioBlock16, frames: Int, dst: Array<FloatArray>) {
        val n = frames.coerceIn(0, src.capacityFrames)
        val m = active
        if (m.identity) {
            for (j in 0 until 12) {
                System.arraycopy(src.planes[j], 0, dst[j], 0, n)
            }
            return
        }
        val rows = m.rows
        val coeffs = m.coeffs
        for (j in 0 until 12) {
            val idx = rows[j]
            val co = coeffs[j]
            val out = dst[j]
            val count = idx.size
            if (count == 0) {
                out.fill(0f, 0, n)
                continue
            }
            for (f in 0 until n) {
                var sum = 0f
                for (k in 0 until count) {
                    sum += co[k] * src.planes[idx[k]][f]
                }
                out[f] = sum
            }
        }
    }

    private fun build(matrix: List<List<Double>>): MatrixData {
        require(matrix.size == 12) { "matrix must have 12 rows, got ${matrix.size}" }
        val rows = Array(12) { IntArray(0) }
        val coeffs = Array(12) { FloatArray(0) }
        var identity = true
        for (j in 0 until 12) {
            val row = matrix[j]
            require(row.size == 16) { "matrix row $j must have 16 columns, got ${row.size}" }
            var nonZero = 0
            for (i in 0 until 16) {
                val v = row[i]
                if (v != 0.0) nonZero++
                if (i == j) {
                    if (v != 1.0) identity = false
                } else if (v != 0.0) {
                    identity = false
                }
            }
            val idx = IntArray(nonZero)
            val co = FloatArray(nonZero)
            var k = 0
            for (i in 0 until 16) {
                val v = row[i]
                if (v != 0.0) {
                    idx[k] = i
                    co[k] = v.toFloat()
                    k++
                }
            }
            rows[j] = idx
            coeffs[j] = co
        }
        return MatrixData(rows, coeffs, identity)
    }
}
