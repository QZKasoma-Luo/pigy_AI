package io.github.qzkasomaluo.pigyai.core.security.applock

import android.os.SystemClock

/** Time since boot, including sleep. Not affected by the user changing the clock. */
fun interface MonotonicClock {
    fun elapsedRealtimeMillis(): Long
}

/** The real clock: [SystemClock.elapsedRealtime]. */
class SystemMonotonicClock : MonotonicClock {
    override fun elapsedRealtimeMillis(): Long = SystemClock.elapsedRealtime()
}
