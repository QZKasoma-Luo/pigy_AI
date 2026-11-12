package io.github.qzkasomaluo.pigyai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dagger.hilt.android.AndroidEntryPoint
import io.github.qzkasomaluo.pigyai.core.designsystem.theme.PigyTheme
import io.github.qzkasomaluo.pigyai.ui.PigyApp

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PigyTheme {
                PigyApp()
            }
        }
    }
}
