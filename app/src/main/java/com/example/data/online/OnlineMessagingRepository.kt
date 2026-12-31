package com.example.data.online

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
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

/**
 * Optional cloud-backed Online Messaging repository.
 * Strictly gated behind authenticated Google Sign-In sessions; never invoked in offline-only mode.
 */
class OnlineMessagingRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Sign in with Google to use online cloud messaging.")
    }

    fun observeConversations(userId: String): Flow<List<OnlineConversation>> = flow {
        val path = "conversations"
        emitAll(
            db.collection(path)
                .whereArrayContains("memberUids", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        OnlineConversation::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ).sortedByDescending { it.lastMessageAt ?: it.updatedAt ?: it.createdAt }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeMessages(userId: String, conversationId: String): Flow<List<OnlineMessage>> = flow {
        val path = "conversations/$conversationId/messages"
        emitAll(
            db.collection("conversations").document(conversationId).collection("messages")
                .whereArrayContains("memberUids", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        OnlineMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    ).sortedBy { it.createdAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun upsertUserProfile(
        displayName: String,
        statusText: String?,
        fingerprint: String?,
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val docPath = "users/$uid"
        return try {
            val safeName = displayName.trim().ifBlank { "Relay User" }.take(60)
            val docRef = db.collection("users").document(uid)
            val snapshot = docRef.get().await()
            if (snapshot.exists()) {
                val update = buildMap<String, Any> {
                    put("displayName", safeName)
                    auth.currentUser?.email?.take(120)?.let { put("email", it) }
                    statusText?.take(120)?.let { put("statusText", it) }
                    fingerprint?.take(128)?.let { put("publicKeyFingerprint", it) }
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.update(update).await()
            } else {
                val create = buildMap<String, Any> {
                    put("userId", uid)
                    put("displayName", safeName)
                    auth.currentUser?.email?.take(120)?.let { put("email", it) }
                    statusText?.take(120)?.let { put("statusText", it) }
                    fingerprint?.take(128)?.let { put("publicKeyFingerprint", it) }
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }
                docRef.set(create).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun createConversation(
        title: String,
        groupChat: Boolean,
        description: String? = null,
        additionalMemberUids: List<String> = emptyList(),
    ): Result<String> {
        val path = "conversations"
        return try {
            val uid = requireUserId()
            val safeTitle = title.trim().ifBlank { "New Chat" }.take(80)
            val members = (listOf(uid) + additionalMemberUids.filter { it.isNotBlank() }).distinct().take(50)
            val docRef = db.collection(path).document()
            val payload = buildMap<String, Any> {
                put("createdBy", uid)
                put("memberUids", members)
                put("title", safeTitle)
                put("groupChat", groupChat)
                description?.trim()?.take(300)?.takeIf { it.isNotEmpty() }?.let { put("description", it) }
                put("lastMessagePreview", "Conversation created")
                put("lastMessageAt", FieldValue.serverTimestamp())
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun sendMessage(
        conversationId: String,
        senderName: String,
        content: String,
        memberUids: List<String>,
        messageType: String = "TEXT",
        replyPreview: String? = null,
        encrypted: Boolean = false,
    ): Result<String> {
        val path = "conversations/$conversationId/messages"
        return try {
            val uid = requireUserId()
            val trimmed = content.trim()
            require(trimmed.isNotEmpty() && trimmed.length <= 4000) { "Message must be 1–4000 characters" }
            val allowedType = messageType.takeIf { it in ALLOWED_MSG_TYPES } ?: "TEXT"
            val members = (listOf(uid) + memberUids.filter { it.isNotBlank() }).distinct().take(50)
            val convRef = db.collection("conversations").document(conversationId)
            val msgRef = convRef.collection("messages").document()
            val payload = buildMap<String, Any> {
                put("senderId", uid)
                put("senderName", senderName.trim().ifBlank { "Relay User" }.take(60))
                put("content", trimmed)
                put("messageType", allowedType)
                put("encrypted", encrypted)
                replyPreview?.trim()?.take(160)?.takeIf { it.isNotEmpty() }?.let { put("replyPreview", it) }
                put("edited", false)
                put("deleted", false)
                put("memberUids", members)
                put("createdAt", FieldValue.serverTimestamp())
                put("updatedAt", FieldValue.serverTimestamp())
            }
            msgRef.set(payload).await()
            convRef.update(
                mapOf(
                    "lastMessagePreview" to trimmed.take(200),
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(msgRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteMessage(conversationId: String, messageId: String): Result<Unit> {
        val path = "conversations/$conversationId/messages/$messageId"
        return try {
            requireUserId()
            db.document(path).update(
                mapOf(
                    "content" to "This message was deleted",
                    "deleted" to true,
                    "updatedAt" to FieldValue.serverTimestamp(),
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
        val ALLOWED_MSG_TYPES = setOf("TEXT", "VOICE", "IMAGE", "FILE", "ANNOUNCEMENT")
    }
}
