package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.model.AccountStatus
import com.example.data.model.CommentItem
import com.example.data.model.LikeRecord
import com.example.data.model.PublicProfile
import com.example.data.model.SaveRecord
import com.example.data.model.UserAccount
import com.example.data.model.UserRole
import com.example.data.model.VideoItem
import com.example.data.model.VideoStatus
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class ClipVibeRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun isBootstrappedAdminUser(user: FirebaseUser): Boolean {
        return user.email == ADMIN_EMAIL && user.isEmailVerified
    }

    suspend fun ensureUserAccount(firebaseUser: FirebaseUser): Result<Unit> {
        val uid = firebaseUser.uid
        val userDocRef = db.collection("users").document(uid)
        val publicDocRef = db.collection("public_profiles").document(uid)
        return try {
            val existing = userDocRef.get().await()
            if (!existing.exists()) {
                val initialRole = if (isBootstrappedAdminUser(firebaseUser)) {
                    UserRole.ADMIN.raw
                } else {
                    UserRole.USER.raw
                }
                val displayName = firebaseUser.displayName
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.take(60)
                    ?: firebaseUser.email?.substringBefore('@')?.take(60)
                    ?: "Creator"
                val email = firebaseUser.email?.take(200) ?: "$uid@clipvibe.app"
                val avatarUrl = firebaseUser.photoUrl?.toString()?.take(600) ?: ""

                val userPayload = mapOf(
                    "userId" to uid,
                    "email" to email,
                    "displayName" to displayName,
                    "bio" to "",
                    "avatarUrl" to avatarUrl,
                    "role" to initialRole,
                    "status" to AccountStatus.ACTIVE.raw,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                val publicPayload = mapOf(
                    "userId" to uid,
                    "displayName" to displayName,
                    "bio" to "",
                    "avatarUrl" to avatarUrl,
                    "role" to initialRole,
                    "status" to AccountStatus.ACTIVE.raw,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                val batch = db.batch()
                batch.set(userDocRef, userPayload)
                batch.set(publicDocRef, publicPayload)
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, userDocRef.path)
            Result.failure(e)
        }
    }

    fun observeCurrentUser(uid: String): Flow<UserAccount?> {
        val path = "users/$uid"
        return db.collection("users").document(uid)
            .snapshots()
            .map { snapshot ->
                snapshot.toObject(
                    UserAccount::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val exToLog = firestoreError ?: (error as? Exception)
                if (exToLog != null && auth.currentUser?.uid == uid) {
                    handleFirestoreError(exToLog, OperationType.GET, path)
                }
                throw error
            }
    }

    suspend fun updateProfile(
        uid: String,
        displayName: String,
        bio: String,
        avatarUrl: String
    ): Result<Unit> {
        val userDocPath = "users/$uid"
        return try {
            val signedInUid = requireUserId()
            check(signedInUid == uid) { "Signed-in user mismatch" }
            val cleanName = displayName.trim().take(60)
            require(cleanName.isNotEmpty()) { "Display name cannot be empty" }
            val cleanBio = bio.trim().take(200)
            val cleanAvatar = avatarUrl.trim().take(600)

            val batch = db.batch()
            batch.update(
                db.collection("users").document(uid),
                mapOf(
                    "displayName" to cleanName,
                    "bio" to cleanBio,
                    "avatarUrl" to cleanAvatar,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                db.collection("public_profiles").document(uid),
                mapOf(
                    "displayName" to cleanName,
                    "bio" to cleanBio,
                    "avatarUrl" to cleanAvatar,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, userDocPath)
            Result.failure(e)
        }
    }

    fun observeActiveVideos(): Flow<List<VideoItem>> {
        val path = "videos"
        return db.collection("videos")
            .whereEqualTo("status", VideoStatus.ACTIVE.raw)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    VideoItem::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val exToLog = firestoreError ?: (error as? Exception)
                if (exToLog != null && auth.currentUser != null) {
                    handleFirestoreError(exToLog, OperationType.LIST, path)
                }
                throw error
            }
    }

    fun observeUserLikedVideoIds(uid: String): Flow<Set<String>> = flow {
        val path = "likes"
        emitAll(
            db.collection("likes")
                .whereEqualTo("userId", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        LikeRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).map { it.videoId }.toSet()
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exToLog = firestoreError ?: (error as? Exception)
                    if (exToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeUserSavedVideoIds(uid: String): Flow<Set<String>> = flow {
        val path = "saves"
        emitAll(
            db.collection("saves")
                .whereEqualTo("userId", uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SaveRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).map { it.videoId }.toSet()
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exToLog = firestoreError ?: (error as? Exception)
                    if (exToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeComments(videoId: String): Flow<List<CommentItem>> {
        val path = "comments"
        return db.collection("comments")
            .whereEqualTo("status", "active")
            .whereEqualTo("videoId", videoId)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    CommentItem::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ).sortedBy { it.createdAt ?: Timestamp(0, 0) }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val exToLog = firestoreError ?: (error as? Exception)
                if (exToLog != null && auth.currentUser != null) {
                    handleFirestoreError(exToLog, OperationType.LIST, path)
                }
                throw error
            }
    }

    suspend fun publishVideo(
        authorName: String,
        authorAvatarUrl: String,
        videoUrl: String,
        originalFormat: String,
        fileSizeBytes: Long,
        durationMs: Long,
        caption: String,
        hashtags: List<String>
    ): Result<String> {
        var docPath = "videos"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("videos").document()
            docPath = docRef.path

            val cleanCaption = caption.trim().take(300)
            val cleanHashtags = hashtags
                .map { it.trim().take(40) }
                .filter { it.isNotBlank() }
                .take(10)

            val payload = mapOf(
                "authorId" to uid,
                "authorName" to authorName.trim().ifEmpty { "Creator" }.take(60),
                "authorAvatarUrl" to authorAvatarUrl.trim().take(600),
                "videoUrl" to videoUrl.trim().take(1000),
                "originalFormat" to originalFormat.lowercase().ifEmpty { "mp4" }.take(20),
                "transcodedFormat" to "mp4",
                "fileSizeBytes" to fileSizeBytes.coerceAtLeast(0L),
                "durationMs" to durationMs.coerceAtLeast(0L),
                "caption" to cleanCaption,
                "hashtags" to cleanHashtags,
                "likesCount" to 0L,
                "commentsCount" to 0L,
                "savesCount" to 0L,
                "status" to VideoStatus.ACTIVE.raw,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleLike(videoId: String, currentlyLiked: Boolean): Result<Unit> {
        var path = "likes"
        return try {
            val uid = requireUserId()
            require(videoId.isNotBlank()) { "Video ID required" }
            val likeId = "${uid}_$videoId"
            path = "likes/$likeId"
            val likeRef = db.collection("likes").document(likeId)
            val videoRef = db.collection("videos").document(videoId)

            val batch = db.batch()
            if (currentlyLiked) {
                batch.delete(likeRef)
                batch.update(
                    videoRef,
                    mapOf(
                        "likesCount" to FieldValue.increment(-1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.set(
                    likeRef,
                    mapOf(
                        "userId" to uid,
                        "videoId" to videoId,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.update(
                    videoRef,
                    mapOf(
                        "likesCount" to FieldValue.increment(1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleSave(videoId: String, currentlySaved: Boolean): Result<Unit> {
        var path = "saves"
        return try {
            val uid = requireUserId()
            require(videoId.isNotBlank()) { "Video ID required" }
            val saveId = "${uid}_$videoId"
            path = "saves/$saveId"
            val saveRef = db.collection("saves").document(saveId)
            val videoRef = db.collection("videos").document(videoId)

            val batch = db.batch()
            if (currentlySaved) {
                batch.delete(saveRef)
                batch.update(
                    videoRef,
                    mapOf(
                        "savesCount" to FieldValue.increment(-1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                batch.set(
                    saveRef,
                    mapOf(
                        "userId" to uid,
                        "videoId" to videoId,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                batch.update(
                    videoRef,
                    mapOf(
                        "savesCount" to FieldValue.increment(1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun addComment(
        videoId: String,
        authorName: String,
        authorAvatarUrl: String,
        text: String
    ): Result<Unit> {
        var path = "comments"
        return try {
            val uid = requireUserId()
            val cleanText = text.trim().take(300)
            require(cleanText.isNotEmpty()) { "Comment cannot be empty" }
            val commentRef = db.collection("comments").document()
            path = commentRef.path
            val videoRef = db.collection("videos").document(videoId)

            val batch = db.batch()
            batch.set(
                commentRef,
                mapOf(
                    "videoId" to videoId,
                    "userId" to uid,
                    "authorName" to authorName.trim().ifEmpty { "Creator" }.take(60),
                    "authorAvatarUrl" to authorAvatarUrl.trim().take(600),
                    "text" to cleanText,
                    "status" to "active",
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                videoRef,
                mapOf(
                    "commentsCount" to FieldValue.increment(1L),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteVideo(videoId: String): Result<Unit> {
        val path = "videos/$videoId"
        return try {
            requireUserId()
            db.collection("videos").document(videoId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Admin RBAC Operations (Strictly gated in Firestore Rules & UI Middleware) ---

    fun observeAllUsersForAdmin(): Flow<List<UserAccount>> {
        val path = "users"
        return db.collection("users")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    UserAccount::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val exToLog = firestoreError ?: (error as? Exception)
                if (exToLog != null && auth.currentUser != null) {
                    handleFirestoreError(exToLog, OperationType.LIST, path)
                }
                throw error
            }
    }

    fun observeAllVideosForAdmin(): Flow<List<VideoItem>> {
        val path = "videos"
        return db.collection("videos")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    VideoItem::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
            }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val exToLog = firestoreError ?: (error as? Exception)
                if (exToLog != null && auth.currentUser != null) {
                    handleFirestoreError(exToLog, OperationType.LIST, path)
                }
                throw error
            }
    }

    suspend fun setUserBanStatus(targetUserId: String, banned: Boolean): Result<Unit> {
        val path = "users/$targetUserId"
        return try {
            requireUserId()
            val nextStatus = if (banned) AccountStatus.BANNED.raw else AccountStatus.ACTIVE.raw
            val batch = db.batch()
            batch.update(
                db.collection("users").document(targetUserId),
                mapOf(
                    "status" to nextStatus,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                db.collection("public_profiles").document(targetUserId),
                mapOf(
                    "status" to nextStatus,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun setVideoModerationStatus(videoId: String, removed: Boolean): Result<Unit> {
        val path = "videos/$videoId"
        return try {
            requireUserId()
            val nextStatus = if (removed) VideoStatus.REMOVED.raw else VideoStatus.ACTIVE.raw
            db.collection("videos").document(videoId).update(
                mapOf(
                    "status" to nextStatus,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    private companion object {
        const val ADMIN_EMAIL = "t23917293@gmail.com"
    }
}
