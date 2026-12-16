package ink.tooru.bicobico.ui

import ink.tooru.bicobico.domain.model.*

internal data class SearchUiState(
    val entries: List<SearchHit> = emptyList(),
    val more: Boolean = false,
    val loading: Boolean = true,
    val error: String = "",
    val page: Int = 1
)

internal sealed interface SearchEvent {
    data class Submit(val term: String,val kind: SearchKind,val order: String): SearchEvent
    data object More: SearchEvent
    data object Refresh: SearchEvent
    data object Retry: SearchEvent
    data object Close: SearchEvent
}
