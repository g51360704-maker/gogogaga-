package com.example.ui.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.CommentItem
import com.example.data.model.UiState
import com.example.data.model.UserAccount
import com.example.data.model.VideoItem
import com.example.data.repository.ClipVibeRepository
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(
    private val repository: ClipVibeRepository,
    private val currentUserId: String
) : ViewModel() {

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    private val _selectedVideoForComments = MutableStateFlow<String?>(null)
    val selectedVideoForComments: StateFlow<String?> = _selectedVideoForComments.asStateFlow()

    val currentUserState: StateFlow<UiState<UserAccount?>> =
        repository.observeCurrentUser(currentUserId)
            .map<UserAccount?, UiState<UserAccount?>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = unwrapFirestoreException(error)
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing current user", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to load user profile"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val feedVideosState: StateFlow<UiState<List<VideoItem>>> =
        repository.observeActiveVideos()
            .map<List<VideoItem>, UiState<List<VideoItem>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = unwrapFirestoreException(error)
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Error observing feed videos", rootError)
                emit(UiState.Error(rootError.message ?: "Failed to load video feed"))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val likedVideoIds: StateFlow<Set<String>> =
        repository.observeUserLikedVideoIds(currentUserId)
            .catch { error ->
                val firestoreError = unwrapFirestoreException(error)
                if (firestoreError == null && error is CancellationException) throw error
                Log.w(TAG, "Error observing likes", firestoreError ?: error)
                emit(emptySet())
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = emptySet()
            )

    val savedVideoIds: StateFlow<Set<String>> =
        repository.observeUserSavedVideoIds(currentUserId)
            .catch { error ->
                val firestoreError = unwrapFirestoreException(error)
                if (firestoreError == null && error is CancellationException) throw error
                Log.w(TAG, "Error observing saves", firestoreError ?: error)
                emit(emptySet())
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = emptySet()
            )

    val commentsState: StateFlow<UiState<List<CommentItem>>> =
        _selectedVideoForComments
            .flatMapLatest { videoId ->
                if (videoId.isNullOrBlank()) {
                    flowOf(UiState.Success(emptyList()))
                } else {
                    repository.observeComments(videoId)
                        .map<List<CommentItem>, UiState<List<CommentItem>>> { UiState.Success(it) }
                        .catch { error ->
                            val firestoreError = unwrapFirestoreException(error)
                            if (firestoreError == null && error is CancellationException) throw error
                            val rootError = firestoreError ?: error
                            Log.w(TAG, "Error observing comments", rootError)
                            emit(UiState.Error(rootError.message ?: "Failed to load comments"))
                        }
                }
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    fun bootstrapUser(firebaseUser: FirebaseUser) {
        viewModelScope.launch {
            val result = repository.ensureUserAccount(firebaseUser)
            result.onFailure {
                _toastEvents.tryEmit(it.localizedMessage ?: "Profile sync failed")
            }
        }
    }

    fun openComments(videoId: String?) {
        _selectedVideoForComments.value = videoId
    }

    fun toggleLike(videoId: String) {
        val currentlyLiked = likedVideoIds.value.contains(videoId)
        viewModelScope.launch {
            val res = repository.toggleLike(videoId, currentlyLiked)
            res.onFailure {
                _toastEvents.tryEmit(it.localizedMessage ?: "Unable to update like")
            }
        }
    }

    fun toggleSave(videoId: String) {
        val currentlySaved = savedVideoIds.value.contains(videoId)
        viewModelScope.launch {
            val res = repository.toggleSave(videoId, currentlySaved)
            res.onSuccess {
                _toastEvents.tryEmit(
                    if (currentlySaved) "Removed from Saved" else "Saved to your Profile"
                )
            }
            res.onFailure {
                _toastEvents.tryEmit(it.localizedMessage ?: "Unable to save clip")
            }
        }
    }

    fun postComment(videoId: String, text: String) {
        val user = (currentUserState.value as? UiState.Success)?.data
        val authorName = user?.displayName?.ifBlank { "Creator" } ?: "Creator"
        val avatarUrl = user?.avatarUrl ?: ""
        viewModelScope.launch {
            val res = repository.addComment(videoId, authorName, avatarUrl, text)
            res.onFailure {
                _toastEvents.tryEmit(it.localizedMessage ?: "Failed to post comment")
            }
        }
    }

    fun updateProfile(displayName: String, bio: String, avatarUrl: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            val res = repository.updateProfile(currentUserId, displayName, bio, avatarUrl)
            res.onSuccess {
                _toastEvents.tryEmit("Profile updated")
                onDone()
            }
            res.onFailure {
                _toastEvents.tryEmit(it.localizedMessage ?: "Failed to update profile")
            }
        }
    }

    fun publishVideo(
        videoUrl: String,
        originalFormat: String,
        fileSizeBytes: Long,
        durationMs: Long,
        caption: String,
        hashtags: List<String>,
        onSuccess: () -> Unit
    ) {
        val user = (currentUserState.value as? UiState.Success)?.data
        val authorName = user?.displayName?.ifBlank { "Creator" } ?: "Creator"
        val avatarUrl = user?.avatarUrl ?: ""
        viewModelScope.launch {
            val res = repository.publishVideo(
                authorName = authorName,
                authorAvatarUrl = avatarUrl,
                videoUrl = videoUrl,
                originalFormat = originalFormat,
                fileSizeBytes = fileSizeBytes,
                durationMs = durationMs,
                caption = caption,
                hashtags = hashtags
            )
            res.onSuccess {
                _toastEvents.tryEmit("Video published to Feed!")
                onSuccess()
            }
            res.onFailure {
                _toastEvents.tryEmit(it.localizedMessage ?: "Failed to publish video")
            }
        }
    }

    fun deleteOwnVideo(videoId: String) {
        viewModelScope.launch {
            val res = repository.deleteVideo(videoId)
            res.onSuccess { _toastEvents.tryEmit("Video deleted") }
            res.onFailure { _toastEvents.tryEmit(it.localizedMessage ?: "Delete failed") }
        }
    }

    private fun unwrapFirestoreException(error: Throwable): FirebaseFirestoreException? {
        return generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
    }

    private companion object {
        const val TAG = "MainViewModel"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
