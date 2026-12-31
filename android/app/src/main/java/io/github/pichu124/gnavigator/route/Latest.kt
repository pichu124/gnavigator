package io.github.pichu124.gnavigator.route

import java.util.concurrent.atomic.AtomicInteger

/** Chỉ việc mới nhất còn đáng làm: mỗi việc nhận một câu hỏi "tôi đã cũ chưa", hỏi được từ mọi luồng. */
class Latest {
    private val count = AtomicInteger()

    /** Bắt đầu một việc mới, mọi việc trước đó thành cũ. */
    fun next(): () -> Boolean {
        val mine = count.incrementAndGet()
        return { count.get() != mine }
    }

    fun cancel() {
        count.incrementAndGet()
    }
}
