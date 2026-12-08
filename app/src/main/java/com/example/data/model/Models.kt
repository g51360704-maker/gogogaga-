package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.Exclude
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class UserRole(val raw: String) {
    USER("user"),
    ADMIN("admin");

    companion object {
        fun fromRaw(raw: String?): UserRole =
            entries.firstOrNull { it.raw.equals(raw, ignoreCase = true) } ?: USER
    }
}

enum class AccountStatus(val raw: String) {
    ACTIVE("active"),
    BANNED("banned");

    companion object {
        fun fromRaw(raw: String?): AccountStatus =
            entries.firstOrNull { it.raw.equals(raw, ignoreCase = true) } ?: ACTIVE
    }
}

enum class VideoStatus(val raw: String) {
    ACTIVE("active"),
    REMOVED("removed");

    companion object {
        fun fromRaw(raw: String?): VideoStatus =
            entries.firstOrNull { it.raw.equals(raw, ignoreCase = true) } ?: ACTIVE
    }
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

@Keep
@IgnoreExtraProperties
data class UserAccount(
    @DocumentId val id: String = "",
    val userId: String = "",
    val email: String = "",
    val displayName: String = "",
    val bio: String = "",
    val avatarUrl: String = "",
    val role: String = UserRole.USER.raw,
    val status: String = AccountStatus.ACTIVE.raw,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @get:Exclude
    val parsedRole: UserRole
        get() = UserRole.fromRaw(role)

    @get:Exclude
    val parsedStatus: AccountStatus
        get() = AccountStatus.fromRaw(status)

    @Exclude
    fun hasAdminRole(): Boolean = parsedRole == UserRole.ADMIN

    @Exclude
    fun hasBannedStatus(): Boolean = parsedStatus == AccountStatus.BANNED
}

@Keep
@IgnoreExtraProperties
data class PublicProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val bio: String = "",
    val avatarUrl: String = "",
    val role: String = UserRole.USER.raw,
    val status: String = AccountStatus.ACTIVE.raw,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class VideoItem(
    @DocumentId val id: String = "",
    val authorId: String = "",
    val authorName: String = "",
    val authorAvatarUrl: String = "",
    val videoUrl: String = "",
    val originalFormat: String = "mp4",
    val transcodedFormat: String = "mp4",
    val fileSizeBytes: Long = 0L,
    val durationMs: Long = 0L,
    val caption: String = "",
    val hashtags: List<String> = emptyList(),
    val likesCount: Long = 0L,
    val commentsCount: Long = 0L,
    val savesCount: Long = 0L,
    val status: String = VideoStatus.ACTIVE.raw,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    @get:Exclude
    val parsedStatus: VideoStatus
        get() = VideoStatus.fromRaw(status)
}

@Keep
@IgnoreExtraProperties
data class LikeRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val videoId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class SaveRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val videoId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CommentItem(
    @DocumentId val id: String = "",
    val videoId: String = "",
    val userId: String = "",
    val authorName: String = "",
    val authorAvatarUrl: String = "",
    val text: String = "",
    val status: String = "active",
    @ServerTimestamp val createdAt: Timestamp? = null
)
