package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.UiState
import com.example.data.model.UserAccount
import com.example.data.model.VideoItem
import com.example.data.model.VideoStatus
import com.example.data.repository.ClipVibeRepository
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AdminDashboardStats(
    val totalUsers: Int = 0,
    val bannedUsers: Int = 0,
    val totalVideos: Int = 0,
    val activeVideos: Int = 0,
    val removedVideos: Int = 0,
    val totalLikes: Long = 0L,
    val totalSaves: Long = 0L,
    val totalComments: Long = 0L
)

class AdminViewModel(
    private val repository: ClipVibeRepository,
    private val currentUserId: String
) : ViewModel() {

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    val allUsersState: StateFlow<UiState<List<UserAccount>>> =
        repository.observeAllUsersForAdmin()
            .map<List<UserAccount>, UiState<List<UserAccount>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = unwrapFirestoreException(error)
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Admin failed loading users", rootError)
                emit(UiState.Error(rootError.message ?: "Admin access required to list users"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val allVideosState: StateFlow<UiState<List<VideoItem>>> =
        repository.observeAllVideosForAdmin()
            .map<List<VideoItem>, UiState<List<VideoItem>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = unwrapFirestoreException(error)
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Admin failed loading videos", rootError)
                emit(UiState.Error(rootError.message ?: "Admin access required to manage videos"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val statsState: StateFlow<AdminDashboardStats> =
        combine(allUsersState, allVideosState) { usersUi, videosUi ->
            val users = (usersUi as? UiState.Success)?.data ?: emptyList()
            val videos = (videosUi as? UiState.Success)?.data ?: emptyList()
            AdminDashboardStats(
                totalUsers = users.size,
                bannedUsers = users.count { it.hasBannedStatus() },
                totalVideos = videos.size,
                activeVideos = videos.count { it.parsedStatus == VideoStatus.ACTIVE },
                removedVideos = videos.count { it.parsedStatus == VideoStatus.REMOVED },
                totalLikes = videos.sumOf { it.likesCount },
                totalSaves = videos.sumOf { it.savesCount },
                totalComments = videos.sumOf { it.commentsCount }
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = AdminDashboardStats()
        )

    fun toggleUserBan(user: UserAccount) {
        if (user.userId == currentUserId) {
            _events.tryEmit("Cannot ban your own admin account")
            return
        }
        val nextBanState = !user.hasBannedStatus()
        viewModelScope.launch {
            val res = repository.setUserBanStatus(user.userId, nextBanState)
            res.onSuccess {
                _events.tryEmit(
                    if (nextBanState) "Banned ${user.displayName}" else "Unbanned ${user.displayName}"
                )
            }
            res.onFailure {
                _events.tryEmit(it.localizedMessage ?: "Failed to update user status")
            }
        }
    }

    fun toggleVideoModeration(video: VideoItem) {
        val nextRemoveState = video.parsedStatus == VideoStatus.ACTIVE
        viewModelScope.launch {
            val res = repository.setVideoModerationStatus(video.id, nextRemoveState)
            res.onSuccess {
                _events.tryEmit(
                    if (nextRemoveState) "Video hidden from feed" else "Video restored to feed"
                )
            }
            res.onFailure {
                _events.tryEmit(it.localizedMessage ?: "Moderation action failed")
            }
        }
    }

    fun deleteVideoPermanently(videoId: String) {
        viewModelScope.launch {
            val res = repository.deleteVideo(videoId)
            res.onSuccess { _events.tryEmit("Video permanently deleted") }
            res.onFailure { _events.tryEmit(it.localizedMessage ?: "Delete failed") }
        }
    }

    private fun unwrapFirestoreException(error: Throwable): FirebaseFirestoreException? {
        return generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
    }

    private companion object {
        const val TAG = "AdminViewModel"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
