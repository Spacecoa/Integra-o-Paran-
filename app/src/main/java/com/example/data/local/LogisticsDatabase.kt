package com.example.data.local

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface LogisticsDao {
    @Query("SELECT * FROM delivery_orders ORDER BY id ASC")
    fun observeOrders(): Flow<List<DeliveryOrderEntity>>

    @Query("SELECT COUNT(*) FROM delivery_orders")
    suspend fun countOrders(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOrder(order: DeliveryOrderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertOrders(orders: List<DeliveryOrderEntity>)

    @Query("SELECT * FROM couriers ORDER BY id ASC")
    fun observeCouriers(): Flow<List<CourierEntity>>

    @Query("SELECT COUNT(*) FROM couriers")
    suspend fun countCouriers(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCouriers(couriers: List<CourierEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCourier(courier: CourierEntity)

    @Query("SELECT * FROM offline_regions ORDER BY id ASC")
    fun observeOfflineRegions(): Flow<List<OfflineRegionEntity>>

    @Query("SELECT COUNT(*) FROM offline_regions")
    suspend fun countRegions(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRegions(regions: List<OfflineRegionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRegion(region: OfflineRegionEntity)

    @Query("SELECT * FROM proofs_of_delivery ORDER BY timestampMs DESC")
    fun observeProofsOfDelivery(): Flow<List<ProofOfDeliveryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProofOfDelivery(proof: ProofOfDeliveryEntity)

    @Query("DELETE FROM proofs_of_delivery")
    suspend fun clearProofsOfDelivery()
}

@Database(
    entities = [
        DeliveryOrderEntity::class,
        CourierEntity::class,
        OfflineRegionEntity::class,
        ProofOfDeliveryEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class LogisticsDatabase : RoomDatabase() {
    abstract fun logisticsDao(): LogisticsDao
}
