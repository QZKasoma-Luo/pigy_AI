package io.github.qzkasomaluo.pigyai.feature.notes.ui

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
fun NotesScreen(modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.tab_notes)) })
        },
    ) { innerPadding ->
        EmptyState(
            iconRes = R.drawable.ic_sticky_note_2,
            title = stringResource(R.string.notes_empty_title),
            message = stringResource(R.string.notes_empty_message),
            modifier = Modifier.padding(innerPadding),
        )
    }
}

@Preview(name = "Light")
@Composable
private fun NotesScreenLightPreview() {
    PigyTheme(darkTheme = false) {
        NotesScreen()
    }
}

@Preview(name = "Dark")
@Composable
private fun NotesScreenDarkPreview() {
    PigyTheme(darkTheme = true) {
        NotesScreen()
    }
}
