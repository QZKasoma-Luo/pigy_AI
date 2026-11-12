package io.github.qzkasomaluo.pigyai.core.security.auth

import android.app.KeyguardManager
import android.content.Context

/** Whether the device has a PIN, pattern or password. Without one the Keystore cannot create the vault key. */
fun interface DeviceSecurity {
    fun hasSecureLockScreen(): Boolean
}

class KeyguardDeviceSecurity(context: Context) : DeviceSecurity {

    private val keyguardManager = context.getSystemService(KeyguardManager::class.java)

    override fun hasSecureLockScreen(): Boolean = keyguardManager?.isDeviceSecure == true
}
