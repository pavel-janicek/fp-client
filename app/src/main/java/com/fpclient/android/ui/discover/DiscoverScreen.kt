package com.fpclient.android.ui.discover

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.fpclient.android.AppContainer
import com.fpclient.android.data.dto.UserDto
import com.fpclient.android.data.network.ApiResult
import com.fpclient.android.data.repository.UserRepository
import com.fpclient.android.ui.components.EmptyState
import com.fpclient.android.ui.components.ErrorState
import com.fpclient.android.ui.components.LoadingIndicator
import com.fpclient.android.ui.components.UserAvatar
import com.fpclient.android.data.session.SessionStore
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch

class DiscoverViewModel(
    private val users: UserRepository,
    private val ownUsername: suspend () -> String = { "" },
) : ViewModel() {

    data class UiState(
        val loading: Boolean = false,
        val error: String? = null,
        val query: String = "",
        val results: List<UserDto> = emptyList(),
        /** Handles ([UserDto.fullHandle]) currently mid follow request, so the button can show a spinner. */
        val busyUsers: Set<String> = emptySet(),
        /**
         * The viewer's follow status per handle: NONE, PENDING, ACCEPTED or REJECTED, as the
         * server names it. A handle missing here is still being asked about (no button yet).
         */
        val followStatuses: Map<String, String> = emptyMap(),
        /** The signed-in user's own handle: their row gets no follow button. */
        val ownHandle: String? = null,
    )

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private val queryFlow = MutableStateFlow("")

    init {
        viewModelScope.launch {
            @OptIn(FlowPreview::class)
            queryFlow.debounce(350).collect { q ->
                if (q.isBlank()) {
                    browse()
                } else {
                    search(q)
                }
            }
        }
    }

    fun onQueryChange(query: String) {
        _ui.value = _ui.value.copy(query = query)
        queryFlow.value = query.trim()
    }

    fun retry() {
        val q = _ui.value.query.trim()
        if (q.isBlank()) {
            viewModelScope.launch { browse() }
        } else {
            viewModelScope.launch { search(q) }
        }
    }

    private suspend fun search(query: String) {
        _ui.value = _ui.value.copy(loading = true, error = null)
        val cleaned = query.trim()
        val hasRemoteHost = cleaned.contains('@') &&
            cleaned.substringAfter('@').isNotBlank() &&
            cleaned.substringAfter('@').substringBefore(' ').isNotBlank()

        if (hasRemoteHost) {
            // Federated handle (@user@host) — server search doesn't do remote lookup,
            // so resolve via the dedicated discover-remote endpoint instead.
            searchFederated(cleaned)
        } else {
            searchLocal(cleaned)
        }
    }

    private suspend fun searchFederated(query: String) {
        when (val result = users.discoverRemote(query)) {
            is ApiResult.Success -> {
                val actor = result.data
                val asUserDto = UserDto(
                    id = null,
                    username = actor.username,
                    displayName = actor.displayName,
                    avatarUrl = actor.avatarUrl,
                    bio = actor.bioHtml ?: actor.bio,
                    actorUri = actor.actorUri,
                    domain = actor.domain,
                    handle = actor.handle,
                )
                _ui.value = _ui.value.copy(
                    loading = false,
                    results = listOf(asUserDto),
                    followStatuses = mapOf(asUserDto.fullHandle to (actor.followStatus ?: "NONE")),
                )
            }
            is ApiResult.Error ->
                _ui.value = _ui.value.copy(loading = false, error = result.message)
        }
    }

    private suspend fun searchLocal(query: String) {
        when (val result = users.search(query)) {
            is ApiResult.Success -> showLocal(result.data.content)
            is ApiResult.Error -> _ui.value = _ui.value.copy(loading = false, error = result.message)
        }
    }

    /**
     * Shows local search or browse hits, then asks the server how the viewer follows each.
     * Search and browse do not carry that (their `isFollowing` is never filled), so every row
     * used to offer "Request to follow", even for athletes already followed (4.5.0).
     */
    private suspend fun showLocal(results: List<UserDto>) {
        val own = ownUsername().takeIf { it.isNotBlank() }
        val ownHandle = results.firstOrNull { own != null && it.username.equals(own, ignoreCase = true) }?.fullHandle
        _ui.value = _ui.value.copy(loading = false, results = results, ownHandle = ownHandle, followStatuses = emptyMap())
        val statuses = coroutineScope {
            results.filter { it.fullHandle != ownHandle && !it.username.isNullOrBlank() }.map { user ->
                async { user.fullHandle to followStatusOf(user.username!!) }
            }.awaitAll()
        }.toMap()
        // Another search may have replaced the list meanwhile: keep only what still shows.
        val shown = _ui.value.results.map { it.fullHandle }.toSet()
        _ui.value = _ui.value.copy(followStatuses = _ui.value.followStatuses + statuses.filterKeys { it in shown })
    }

    /** NONE when the server cannot say, so the row still offers to follow. */
    private suspend fun followStatusOf(username: String): String =
        when (val result = users.followStatus(username)) {
            is ApiResult.Success -> when {
                result.data.isAccepted -> "ACCEPTED"
                result.data.isPending -> "PENDING"
                else -> result.data.status?.uppercase() ?: "NONE"
            }
            is ApiResult.Error -> "NONE"
        }

    private suspend fun browse() {
        _ui.value = _ui.value.copy(loading = true, error = null)
        when (val result = users.browse()) {
            is ApiResult.Success -> showLocal(result.data.content)
            is ApiResult.Error -> _ui.value = _ui.value.copy(loading = false, error = result.message)
        }
    }

    /**
     * Sends a follow request. A row offers it only while not following and nothing is pending,
     * so a second tap cannot send the request again. On success the row shows the server's new
     * status for a local athlete (it may accept at once), or "Request sent" for a remote one.
     */
    fun follow(user: UserDto) {
        val handle = user.fullHandle
        if (handle in _ui.value.busyUsers || followButton(_ui.value.followStatuses[handle]) != FollowButton.REQUEST) return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(busyUsers = _ui.value.busyUsers + handle, error = null)
            val result = users.follow(handle)
            val status = when {
                result is ApiResult.Error -> _ui.value.followStatuses[handle]
                user.domain == null && !user.username.isNullOrBlank() ->
                    followStatusOf(user.username).takeIf { it != "NONE" } ?: "PENDING"
                else -> "PENDING"
            }
            _ui.value = _ui.value.copy(
                busyUsers = _ui.value.busyUsers - handle,
                followStatuses = if (status == null) _ui.value.followStatuses else _ui.value.followStatuses + (handle to status),
                error = if (result is ApiResult.Error) result.message else null,
            )
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                DiscoverViewModel(container.userRepository) { container.sessionStore.currentSession().username }
            }
        }
    }
}

/** What a Discover row offers for the viewer's follow [status] (the server's NONE/PENDING/ACCEPTED/REJECTED). */
enum class FollowButton { REQUEST, SENT, FOLLOWING }

fun followButton(status: String?): FollowButton = when (status?.uppercase()) {
    "ACCEPTED" -> FollowButton.FOLLOWING
    "PENDING" -> FollowButton.SENT
    else -> FollowButton.REQUEST
}
