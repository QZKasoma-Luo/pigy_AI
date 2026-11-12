package io.github.qzkasomaluo.pigyai.feature.reminders.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import io.github.qzkasomaluo.pigyai.R
import io.github.qzkasomaluo.pigyai.core.designsystem.component.EmptyState
import io.github.qzkasomaluo.pigyai.core.designsystem.theme.PigyTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemindersScreen(modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.tab_reminders)) })
        },
    ) { innerPadding ->
        EmptyState(
            iconRes = R.drawable.ic_alarm,
            title = stringResource(R.string.reminders_empty_title),
            message = stringResource(R.string.reminders_empty_message),
            modifier = Modifier.padding(innerPadding),
        )
    }
}

@Preview(name = "Light")
@Composable
private fun RemindersScreenLightPreview() {
    PigyTheme(darkTheme = false) {
        RemindersScreen()
    }
}

@Preview(name = "Dark")
@Composable
private fun RemindersScreenDarkPreview() {
    PigyTheme(darkTheme = true) {
        RemindersScreen()
    }
}
