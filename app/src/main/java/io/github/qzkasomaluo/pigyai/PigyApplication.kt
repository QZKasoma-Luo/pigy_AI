package io.github.qzkasomaluo.pigyai

import android.app.Application
import androidx.lifecycle.ProcessLifecycleOwner
import dagger.hilt.android.HiltAndroidApp
import io.github.qzkasomaluo.pigyai.core.security.applock.AutoLock
import javax.inject.Inject

@HiltAndroidApp
class PigyApplication : Application() {

    @Inject
    lateinit var autoLock: AutoLock

    override fun onCreate() {
        super.onCreate()
        // Track the whole app going to the background and returning: AutoLock starts and checks
        // the lock timer from these callbacks (see docs/SECURITY_DESIGN.md, auto-lock).
        ProcessLifecycleOwner.get().lifecycle.addObserver(autoLock)
    }
}
