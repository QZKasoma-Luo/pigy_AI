package io.github.qzkasomaluo.pigyai.core.security.testing

import io.github.qzkasomaluo.pigyai.core.security.applock.MonotonicClock

/** Manual clock: advances only when the test says so, independently of the coroutine scheduler. */
class FakeMonotonicClock(
    private var nowMillis: Long = 0L,
) : MonotonicClock {

    override fun elapsedRealtimeMillis(): Long = nowMillis

    fun advanceBy(millis: Long) {
        nowMillis += millis
    }
}
