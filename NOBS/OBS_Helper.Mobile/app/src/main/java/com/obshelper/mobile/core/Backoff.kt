package com.obshelper.mobile.core

/**
 * 断线重连退避（协议 v1 §6.4）。
 *
 * 序列固定为 0.5 / 1 / 2 秒；连续 3 次失败后停止自动重试，改为界面上的手动重连，
 * 避免无限重试耗电（规划 §7.3）。
 */
class ReconnectBackoff(
    private val delaysMs: LongArray = longArrayOf(500L, 1_000L, 2_000L),
    private val maxAttempts: Int = 3,
) {
    private var used = 0

    /** 已经用掉的自动重试次数。 */
    val attempts: Int get() = used

    /** 自动重试是否已经用尽（用尽后必须人工触发）。 */
    val exhausted: Boolean get() = used >= maxAttempts

    /** 取下一次退避毫秒数；返回 null 表示不再自动重试。 */
    fun nextDelayMs(): Long? {
        if (exhausted) return null
        val delay = delaysMs[minOf(used, delaysMs.lastIndex)]
        used++
        return delay
    }

    /** 连接成功后复位计数。 */
    fun reset() {
        used = 0
    }
}
