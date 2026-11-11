# Example: Notes list ViewModel

> Example of a well-scoped ticket. It assumes the hub has already committed the contract below,
> plus Hilt and kotlinx-coroutines-test in the version catalog. Adjust package names to your app.

## Goal
The notes list screen gets a ViewModel that turns the repository's note stream into list UI
state, with search and delete.

## Read first
- `app/src/main/java/**/core/notes/Note.kt`: the model
- `app/src/main/java/**/core/notes/NoteRepository.kt`: the data contract
- `app/src/main/java/**/feature/notes/list/NotesListUiState.kt`: the state to emit

## Contract
Already on the base branch:

```kotlin
data class Note(val id: Long, val title: String, val body: String, val updatedAtMillis: Long)

interface NoteRepository {
    fun observeNotes(): Flow<List<Note>>
    suspend fun delete(id: Long)
}

sealed interface NotesListUiState {
    data object Loading : NotesListUiState
    data object Empty : NotesListUiState
    data class Content(val notes: List<Note>, val query: String) : NotesListUiState
}
```

Implement:

```kotlin
@HiltViewModel
class NotesListViewModel @Inject constructor(
    private val repository: NoteRepository,
) : ViewModel() {
    val uiState: StateFlow<NotesListUiState>
    fun onQueryChange(query: String)
    fun onDelete(id: Long)
}
```

## Allowed paths
- `app/src/main/java/**/feature/notes/list/NotesListViewModel.kt`
- `app/src/test/java/**/feature/notes/list/**`

## Acceptance criteria
1. Emits `Loading` until the repository's first emission, then `Empty` for an empty list,
   otherwise `Content` sorted by `updatedAtMillis`, newest first.
2. `onQueryChange` filters case-insensitively on title and body, and `Content.query` holds the
   current query. A query that matches nothing gives `Content(emptyList(), query)`, not `Empty`.
3. `onDelete` calls `repository.delete(id)` in `viewModelScope`.
4. `uiState` is built with `stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Loading)`.
5. Unit tests use a hand-written `FakeNoteRepository` backed by `MutableStateFlow` and cover:
   loading then empty, sorting, filtering, a query with no matches, delete.
6. `hub/gate.sh .` passes.

## Out of scope
- The Compose screen, navigation, the Room implementation.

## Notes
- In tests, call `Dispatchers.setMain(StandardTestDispatcher())` (a small JUnit rule in the test
  folder is fine) and collect `uiState` in `backgroundScope` so `WhileSubscribed` starts upstream.
- If Hilt or kotlinx-coroutines-test is missing from the version catalog, stop with `BLOCKED:`.
