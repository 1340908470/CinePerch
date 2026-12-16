package ink.tooru.bicobico.ui

import ink.tooru.bicobico.data.Account
import ink.tooru.bicobico.data.RemoteSearchRepository
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import ink.tooru.bicobico.content.readable
import ink.tooru.bicobico.data.SearchRepository
import ink.tooru.bicobico.data.PageIndex
import ink.tooru.bicobico.domain.model.SearchHit
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class SearchViewModel(private val repository: SearchRepository) : ViewModel() {
    companion object {
        fun factory(account: Account) = viewModelFactory {
            initializer { SearchViewModel(RemoteSearchRepository(account)) }
        }
    }
    private val results = MutableStateFlow(SearchUiState())
    val state = results.asStateFlow()
    private var active: SearchEvent.Submit? = null
    private var page = 1
    private val pageIndex = PageIndex<SearchHit,String> { it.key }
    private var job: Job? = null

    fun handle(event: SearchEvent) {
        when (event) {
            is SearchEvent.Submit -> { active = event; page = 1; results.value = SearchUiState() }
            SearchEvent.Refresh -> page = 1
            SearchEvent.More -> if (state.value.more && !state.value.loading && state.value.error.isBlank()) page++ else return
            SearchEvent.Close -> {
                job?.cancel()
                active = null
                results.value = SearchUiState()
                return
            }
            SearchEvent.Retry -> Unit
        }
        val query = active ?: return
        job?.cancel()
        val request = page
        results.value = state.value.copy(loading = true,error = "",page = request)
        job = viewModelScope.launch {
            try {
                val response = repository.lookup(query.term,query.kind,request,query.order)
                val items = if (request == 1) response.entries else pageIndex.append(state.value.entries,response.entries)
                results.value = SearchUiState(items,response.more,false,page = request)
            } catch (e: Exception) {
                results.value = state.value.copy(loading = false,error = e.readable())
            }
        }
    }
}
