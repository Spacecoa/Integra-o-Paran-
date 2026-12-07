package com.example.data.remote

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.example.domain.model.Courier
import com.example.domain.model.DeliveryOrder
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

@Keep
@IgnoreExtraProperties
data class FleetUnitSync(
    @DocumentId val id: String = "",
    val userId: String = "",
    val courierId: String = "",
    val name: String = "",
    val vehicleType: String = "MOTO_EXPRESS",
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val headingDeg: Double = 0.0,
    val speedKmh: Double = 0.0,
    val activeStopsCount: Long = 0L,
    val available: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class DispatchOrderSync(
    @DocumentId val id: String = "",
    val userId: String = "",
    val code: String = "",
    val clientName: String = "",
    val status: String = "AGUARDANDO_MATCH",
    val assignedCourierId: String? = null,
    val payoutBrl: Double = 0.0,
    val estimatedCostBrl: Double = 0.0,
    val pickupDone: Boolean = false,
    val dropoffDone: Boolean = false,
    val podRecorded: Boolean = false,
    val podReceiverName: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class OperationalChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val senderRole: String = "MOTORISTA",
    val senderName: String = "",
    val courierId: String = "",
    val body: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

class CloudFleetRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireSafeId(raw: String, label: String): String {
        val clean = raw.trim()
        require(clean.length in 1..128 && SAFE_ID_REGEX.matches(clean)) {
            "$label inválido para o Firestore"
        }
        return clean
    }

    private fun requireSignedInOwner(expectedUserId: String): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("Usuário precisa estar autenticado com Google.")
        check(uid == expectedUserId) { "Usuário autenticado divergente." }
        return uid
    }

    fun observeFleetUnits(userId: String): Flow<List<FleetUnitSync>> =
        db.collection("users").document(userId).collection("fleet_units")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    FleetUnitSync::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }

    fun observeDispatches(userId: String): Flow<List<DispatchOrderSync>> =
        db.collection("users").document(userId).collection("dispatch_sync")
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    DispatchOrderSync::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }

    fun observeOpsMessages(userId: String): Flow<List<OperationalChatMessage>> =
        db.collection("users").document(userId).collection("ops_messages")
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .limitToLast(60)
            .snapshots()
            .map { snapshot ->
                snapshot.toObjects(
                    OperationalChatMessage::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
            }

    suspend fun syncCourierUnit(userId: String, courier: Courier): Result<Unit> {
        var docPath = "users/$userId/fleet_units/${courier.id}"
        return try {
            val uid = requireSignedInOwner(userId)
            val safeCourierId = requireSafeId(courier.id, "courierId")
            val docRef = db.collection("users").document(uid).collection("fleet_units").document(safeCourierId)
            docPath = docRef.path

            val safeLat = courier.currentLat.coerceIn(-90.0, 90.0)
            val safeLon = courier.currentLon.coerceIn(-180.0, 180.0)
            val safeHeading = ((courier.headingDeg % 360.0) + 360.0) % 360.0
            val safeSpeed = courier.speedKmh.coerceIn(0.0, 250.0)
            val safeStops = courier.activeStopsCount.coerceIn(0, 200).toLong()
            val safeName = courier.name.filter { !it.isISOControl() }.trim().take(80).ifBlank { "Entregador" }

            val existingSnap = docRef.get().await()
            if (!existingSnap.exists()) {
                val createPayload = mapOf(
                    "userId" to uid,
                    "courierId" to safeCourierId,
                    "name" to safeName,
                    "vehicleType" to courier.vehicleType.name,
                    "lat" to safeLat,
                    "lon" to safeLon,
                    "headingDeg" to safeHeading,
                    "speedKmh" to safeSpeed,
                    "activeStopsCount" to safeStops,
                    "available" to courier.isAvailable,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(createPayload).await()
            } else {
                val updatePayload = mapOf(
                    "name" to safeName,
                    "vehicleType" to courier.vehicleType.name,
                    "lat" to safeLat,
                    "lon" to safeLon,
                    "headingDeg" to safeHeading,
                    "speedKmh" to safeSpeed,
                    "activeStopsCount" to safeStops,
                    "available" to courier.isAvailable,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updatePayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun syncOrderState(
        userId: String,
        order: DeliveryOrder,
        estimatedCostBrl: Double,
        podRecorded: Boolean,
        podReceiverName: String?
    ): Result<Unit> {
        var docPath = "users/$userId/dispatch_sync/${order.id}"
        return try {
            val uid = requireSignedInOwner(userId)
            val safeOrderId = requireSafeId(order.id, "orderId")
            val docRef = db.collection("users").document(uid).collection("dispatch_sync").document(safeOrderId)
            docPath = docRef.path

            val safeCode = order.code.trim().take(32).ifBlank { "RG-000" }
            val safeClient = order.clientName.filter { !it.isISOControl() }.trim().take(80).ifBlank { "Cliente" }
            val safePayout = order.payoutBrl.coerceIn(0.0, 50000.0)
            val safeCost = estimatedCostBrl.coerceIn(0.0, 50000.0)
            val cleanCourier = order.assignedCourierId?.trim()?.takeIf { it.isNotBlank() && it.length <= 64 }
            val cleanReceiver = podReceiverName?.filter { !it.isISOControl() }?.trim()?.takeIf { it.isNotBlank() }?.take(80)

            val existingSnap = docRef.get().await()
            if (!existingSnap.exists()) {
                val createPayload = mapOf(
                    "userId" to uid,
                    "code" to safeCode,
                    "clientName" to safeClient,
                    "status" to order.status.name,
                    "assignedCourierId" to cleanCourier,
                    "payoutBrl" to safePayout,
                    "estimatedCostBrl" to safeCost,
                    "pickupDone" to order.pickupCompleted,
                    "dropoffDone" to order.dropoffCompleted,
                    "podRecorded" to podRecorded,
                    "podReceiverName" to cleanReceiver,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                docRef.set(createPayload).await()
            } else {
                val currentRemoteStatus = existingSnap.getString("status")
                if (currentRemoteStatus == "ENTREGUE") {
                    // Terminal state locked by security rules; avoid illegal transition
                    return Result.success(Unit)
                }
                val updatePayload = mapOf(
                    "status" to order.status.name,
                    "assignedCourierId" to (cleanCourier ?: FieldValue.delete()),
                    "estimatedCostBrl" to safeCost,
                    "pickupDone" to order.pickupCompleted,
                    "dropoffDone" to order.dropoffCompleted,
                    "podRecorded" to podRecorded,
                    "podReceiverName" to (cleanReceiver ?: FieldValue.delete()),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.update(updatePayload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun sendOpsMessage(
        userId: String,
        senderRole: String,
        senderName: String,
        courierId: String,
        body: String
    ): Result<Unit> {
        var docPath = "users/$userId/ops_messages"
        return try {
            val uid = requireSignedInOwner(userId)
            val validRole = if (senderRole == "CENTRAL") "CENTRAL" else "MOTORISTA"
            val cleanName = senderName.filter { !it.isISOControl() }.trim().take(80).ifBlank { "Operador" }
            val cleanCourierId = requireSafeId(courierId, "courierId").take(64)
            val cleanBody = body.filter { !it.isISOControl() }.trim().take(280)
            require(cleanBody.isNotEmpty()) { "Mensagem vazia" }

            val docRef = db.collection("users").document(uid).collection("ops_messages").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "senderRole" to validRole,
                "senderName" to cleanName,
                "courierId" to cleanCourierId,
                "body" to cleanBody,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    companion object {
        private val SAFE_ID_REGEX = Regex("^[a-zA-Z0-9_\\-]+$")
    }
}
