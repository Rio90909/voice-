package com.example.firebase

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

@Keep
@IgnoreExtraProperties
data class UserPersonaProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val soulText: String = "Short, calm, direct assistant. Never repeat long suggestion lists.",
    val userBioText: String = "Hands-free English and Urdu voice control user.",
    val voiceCharacter: String = "Calm clear assistant at natural pace",
    val safetyLevel: String = "MEDIUM",
    val talkBackEnabled: Boolean = true,
    val alwaysListeningEnabled: Boolean = false,
    val urduEnabled: Boolean = true,
    val trustedContactName: String = "",
    val trustedContactPhone: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class VoiceMemoryItem(
    @DocumentId val id: String = "",
    val userId: String = "",
    val fact: String = "",
    val category: String = "personal",
    val status: String = "active",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class VoiceScript(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val triggerPhrase: String = "",
    val steps: List<String> = emptyList(),
    val runCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ScheduledMessageDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val recipientName: String = "",
    val recipientPhone: String = "",
    val messageText: String = "",
    val scheduledForEpochMs: Long = 0L,
    val status: String = "scheduled",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class VaultNoteDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val ciphertextB64: String = "",
    val ivB64: String = "",
    val expiresAtEpochMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

/**
 * Cloud Firestore repository strictly bound to R.string.firestore_database_id.
 * Enforces owner UID checks, server timestamps, Result<T> mutations, and structured error logging.
 */
class VoicePilotCloudRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Sign in with Google before accessing cloud memory.")
    }

    // --- Persona Profile (SOUL / USER / Safety / Voice Character) ---

    fun observePersona(userId: String): Flow<UserPersonaProfile?> = flow {
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(UserPersonaProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .catch { error ->
                    logFlowErrorIfSignedIn(error, OperationType.GET, path, userId)
                    throw error
                }
        )
    }

    suspend fun savePersona(profile: UserPersonaProfile): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid"
        return try {
            val docRef = db.collection("users").document(uid)
            val existing = docRef.get().await()
            val safeLevel = if (profile.safetyLevel in setOf("LOW", "MEDIUM", "HIGH")) profile.safetyLevel else "MEDIUM"
            val baseMap = mutableMapOf<String, Any?>(
                "soulText" to profile.soulText.take(2000),
                "userBioText" to profile.userBioText.take(2000),
                "voiceCharacter" to profile.voiceCharacter.take(200),
                "safetyLevel" to safeLevel,
                "talkBackEnabled" to profile.talkBackEnabled,
                "alwaysListeningEnabled" to profile.alwaysListeningEnabled,
                "urduEnabled" to profile.urduEnabled,
                "trustedContactName" to profile.trustedContactName.take(80).ifBlank { null },
                "trustedContactPhone" to profile.trustedContactPhone.take(30).ifBlank { null },
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (existing.exists()) {
                val updates = baseMap.filterValues { it != null }.mapValues { it.value!! }
                docRef.update(updates).await()
            } else {
                baseMap["userId"] = uid
                baseMap["createdAt"] = FieldValue.serverTimestamp()
                val createPayload = baseMap.filterValues { it != null }.mapValues { it.value!! }
                docRef.set(createPayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // --- Memories (Personal, Task Tips, Family Board, Review Queue) ---

    fun observeMemories(userId: String): Flow<List<VoiceMemoryItem>> = flow {
        val path = "users/$userId/memories"
        emitAll(
            db.collection("users").document(userId).collection("memories")
                .snapshots()
                .map { snap ->
                    snap.toObjects(VoiceMemoryItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    logFlowErrorIfSignedIn(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    suspend fun addMemory(
        fact: String,
        category: String = "personal",
        status: String = "active"
    ): Result<Unit> {
        var path = "users/unknown/memories"
        return try {
            val uid = requireUserId()
            val cleanFact = fact.trim().take(500)
            require(cleanFact.isNotEmpty()) { "Memory text cannot be empty." }
            val safeCat = if (category in setOf("personal", "task_tip", "family_board", "shortcut")) category else "personal"
            val safeStatus = if (status in setOf("active", "pending_review")) status else "active"
            val docRef = db.collection("users").document(uid).collection("memories").document()
            path = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "fact" to cleanFact,
                    "category" to safeCat,
                    "status" to safeStatus,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun approveMemory(memoryId: String): Result<Unit> {
        var path = "users/unknown/memories/$memoryId"
        return try {
            val uid = requireUserId()
            require(memoryId.isNotBlank())
            val docRef = db.collection("users").document(uid).collection("memories").document(memoryId)
            path = docRef.path
            docRef.update(
                mapOf("status" to "active", "updatedAt" to FieldValue.serverTimestamp())
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteMemory(memoryId: String): Result<Unit> {
        var path = "users/unknown/memories/$memoryId"
        return try {
            val uid = requireUserId()
            require(memoryId.isNotBlank())
            val docRef = db.collection("users").document(uid).collection("memories").document(memoryId)
            path = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Do-It-Once Scripts ---

    fun observeScripts(userId: String): Flow<List<VoiceScript>> = flow {
        val path = "users/$userId/scripts"
        emitAll(
            db.collection("users").document(userId).collection("scripts")
                .snapshots()
                .map { snap ->
                    snap.toObjects(VoiceScript::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.updatedAt ?: it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    logFlowErrorIfSignedIn(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    suspend fun saveScript(name: String, triggerPhrase: String, steps: List<String>): Result<Unit> {
        var path = "users/unknown/scripts"
        return try {
            val uid = requireUserId()
            val cleanSteps = steps.map { it.trim().take(200) }.filter { it.isNotEmpty() }.take(25)
            require(cleanSteps.isNotEmpty()) { "Script must have at least one step." }
            val docRef = db.collection("users").document(uid).collection("scripts").document()
            path = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "name" to name.trim().take(80).ifEmpty { "Saved Script" },
                    "triggerPhrase" to triggerPhrase.trim().lowercase().take(120).ifEmpty { name.trim().lowercase().take(120) },
                    "steps" to cleanSteps,
                    "runCount" to 0L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun incrementScriptRunCount(scriptId: String): Result<Unit> {
        var path = "users/unknown/scripts/$scriptId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("scripts").document(scriptId)
            path = docRef.path
            docRef.update(
                mapOf(
                    "runCount" to FieldValue.increment(1L),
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

    suspend fun deleteScript(scriptId: String): Result<Unit> {
        var path = "users/unknown/scripts/$scriptId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("scripts").document(scriptId)
            path = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Scheduled WhatsApp Messages ---

    fun observeScheduledMessages(userId: String): Flow<List<ScheduledMessageDoc>> = flow {
        val path = "users/$userId/scheduled_messages"
        emitAll(
            db.collection("users").document(userId).collection("scheduled_messages")
                .snapshots()
                .map { snap ->
                    snap.toObjects(ScheduledMessageDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.scheduledForEpochMs }
                }
                .catch { error ->
                    logFlowErrorIfSignedIn(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    suspend fun addScheduledMessage(
        recipientName: String,
        recipientPhone: String?,
        messageText: String,
        scheduledForEpochMs: Long
    ): Result<String> {
        var path = "users/unknown/scheduled_messages"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("scheduled_messages").document()
            path = docRef.path
            val payload = mapOf<String, Any?>(
                "userId" to uid,
                "recipientName" to recipientName.trim().take(80),
                "recipientPhone" to recipientPhone?.trim()?.take(30)?.ifBlank { null },
                "messageText" to messageText.trim().take(1000),
                "scheduledForEpochMs" to scheduledForEpochMs.coerceAtLeast(0L),
                "status" to "scheduled",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }.mapValues { it.value!! }
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun markScheduledMessageStatus(messageId: String, newStatus: String): Result<Unit> {
        var path = "users/unknown/scheduled_messages/$messageId"
        return try {
            val uid = requireUserId()
            require(newStatus in setOf("sent", "cancelled"))
            val docRef = db.collection("users").document(uid).collection("scheduled_messages").document(messageId)
            path = docRef.path
            docRef.update(
                mapOf("status" to newStatus, "updatedAt" to FieldValue.serverTimestamp())
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- Encrypted Voice Vault Notes ---

    fun observeVaultNotes(userId: String): Flow<List<VaultNoteDoc>> = flow {
        val path = "users/$userId/vault_notes"
        emitAll(
            db.collection("users").document(userId).collection("vault_notes")
                .snapshots()
                .map { snap ->
                    snap.toObjects(VaultNoteDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    logFlowErrorIfSignedIn(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    suspend fun addVaultNote(
        title: String,
        ciphertextB64: String,
        ivB64: String,
        expiresAtEpochMs: Long
    ): Result<Unit> {
        var path = "users/unknown/vault_notes"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("vault_notes").document()
            path = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "title" to title.trim().take(100).ifEmpty { "Voice Note" },
                    "ciphertextB64" to ciphertextB64.take(16000),
                    "ivB64" to ivB64.take(128),
                    "expiresAtEpochMs" to expiresAtEpochMs.coerceAtLeast(0L),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteVaultNote(noteId: String): Result<Unit> {
        var path = "users/unknown/vault_notes/$noteId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("vault_notes").document(noteId)
            path = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private fun logFlowErrorIfSignedIn(
        error: Throwable,
        op: OperationType,
        path: String,
        expectedUid: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) return
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(exceptionToLog, op, path)
        }
    }
}
