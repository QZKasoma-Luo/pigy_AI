package io.github.qzkasomaluo.pigyai

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.AndroidEntryPoint
import io.github.qzkasomaluo.pigyai.core.designsystem.theme.PigyTheme
import io.github.qzkasomaluo.pigyai.core.security.applock.AppLock
import io.github.qzkasomaluo.pigyai.core.settings.SettingsRepository
import io.github.qzkasomaluo.pigyai.ui.PigyRoot
import javax.inject.Inject
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var appLock: AppLock

    @Inject
    lateinit var settings: SettingsRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Secure by default: the flag goes up before any content can draw, and only the user
        // explicitly turning screenshot protection off removes it again (see SECURITY_DESIGN.md).
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                settings.security.collect { security ->
                    if (security.screenshotProtection) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }
            }
        }
        setContent {
            PigyTheme {
                val vaultState by appLock.state.collectAsStateWithLifecycle()
                PigyRoot(vaultState)
            }
        }
    }
}
