package com.example.data

import android.content.Context
import com.example.R
import com.example.model.ItineraryStop
import com.example.model.LocalPlace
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
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class ItineraryRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireActiveUid(expectedUserId: String): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        check(uid == expectedUserId) { "Signed-in user changed; refusing cross-user access." }
        return uid
    }

    fun observeItinerary(userId: String): Flow<List<ItineraryStop>> = flow {
        val uid = requireActiveUid(userId)
        val path = "users/$uid/itinerary"
        emitAll(
            db.collection("users").document(uid).collection("itinerary")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ItineraryStop::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun savePlace(
        userId: String,
        place: LocalPlace,
        dayLabel: String = "Day 1",
        notes: String = ""
    ): Result<Unit> {
        val stopId = ItineraryStop.sanitizeDocId(place.placeKey)
        val path = "users/$userId/itinerary/$stopId"
        return try {
            val uid = requireActiveUid(userId)
            val payload = ItineraryStop.toCreateMap(
                uid = uid,
                place = place,
                dayLabel = dayLabel,
                notes = notes
            )
            db.collection("users").document(uid)
                .collection("itinerary").document(stopId)
                .set(payload)
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateStopDetails(
        userId: String,
        stopId: String,
        notes: String,
        dayLabel: String
    ): Result<Unit> {
        val path = "users/$userId/itinerary/$stopId"
        return try {
            val uid = requireActiveUid(userId)
            require(stopId.isNotBlank()) { "Stop ID must not be blank" }
            val trimmedNotes = notes.trim().take(500)
            val trimmedDay = dayLabel.trim().ifBlank { "Day 1" }.take(40)
            db.collection("users").document(uid)
                .collection("itinerary").document(stopId)
                .update(
                    mapOf(
                        "notes" to trimmedNotes,
                        "dayLabel" to trimmedDay,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleVisited(
        userId: String,
        stopId: String,
        visited: Boolean
    ): Result<Unit> {
        val path = "users/$userId/itinerary/$stopId"
        return try {
            val uid = requireActiveUid(userId)
            require(stopId.isNotBlank()) { "Stop ID must not be blank" }
            db.collection("users").document(uid)
                .collection("itinerary").document(stopId)
                .update(
                    mapOf(
                        "visited" to visited,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun removeStop(userId: String, stopId: String): Result<Unit> {
        val path = "users/$userId/itinerary/$stopId"
        return try {
            val uid = requireActiveUid(userId)
            require(stopId.isNotBlank()) { "Stop ID must not be blank" }
            db.collection("users").document(uid)
                .collection("itinerary").document(stopId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}
