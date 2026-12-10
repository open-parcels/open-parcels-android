package app.openparcels

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * The offline copy. Each row keeps the server's full JSON (so details, timelines and items are
 * all there offline) plus the few columns the lists sort and search by.
 */
@Entity(tableName = "parcels")
data class ParcelRow(
    @PrimaryKey val id: String,
    val json: String,
    val updatedAt: String,
    val search: String,
    /** True once the detail (timeline, prediction) has been fetched into [json]. */
    val full: Boolean,
)

@Entity(tableName = "orders")
data class OrderRow(
    @PrimaryKey val id: String,
    val json: String,
    val placedAt: String,
    val search: String,
)

/** A queued [Change], sent in [seq] order. */
@Entity(tableName = "pending")
data class PendingRow(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    val target: String,
    val json: String,
)

@Entity(tableName = "meta")
data class MetaRow(@PrimaryKey val key: String, val value: String)

@Dao
interface CacheDao {
    @Query("SELECT * FROM parcels ORDER BY updatedAt DESC")
    fun parcels(): Flow<List<ParcelRow>>

    @Query("SELECT * FROM parcels WHERE id = :id")
    fun parcel(id: String): Flow<ParcelRow?>

    @Query("SELECT * FROM parcels WHERE id = :id")
    suspend fun parcelNow(id: String): ParcelRow?

    @Query("SELECT * FROM orders ORDER BY placedAt DESC")
    fun orders(): Flow<List<OrderRow>>

    @Query("SELECT * FROM orders WHERE id = :id")
    fun order(id: String): Flow<OrderRow?>

    @Upsert
    suspend fun upsertParcels(rows: List<ParcelRow>)

    @Upsert
    suspend fun upsertOrders(rows: List<OrderRow>)

    @Query("DELETE FROM parcels WHERE id NOT IN (:keep)")
    suspend fun pruneParcels(keep: List<String>)

    @Query("DELETE FROM orders WHERE id NOT IN (:keep)")
    suspend fun pruneOrders(keep: List<String>)

    @Query("SELECT * FROM pending ORDER BY seq")
    suspend fun pending(): List<PendingRow>

    @Query("SELECT DISTINCT target FROM pending")
    fun pendingTargets(): Flow<List<String>>

    @Insert
    suspend fun enqueue(row: PendingRow)

    @Update
    suspend fun updatePending(rows: List<PendingRow>)

    @Query("DELETE FROM pending WHERE seq = :seq")
    suspend fun dequeue(seq: Long)

    @Query("DELETE FROM parcels WHERE id = :id")
    suspend fun deleteParcel(id: String)

    @Query("DELETE FROM orders WHERE id = :id")
    suspend fun deleteOrder(id: String)

    @Query("DELETE FROM pending")
    suspend fun clearPending()

    @Query("SELECT * FROM orders WHERE id = :id")
    suspend fun orderNow(id: String): OrderRow?

    @Query("SELECT value FROM meta WHERE `key` = :key")
    fun meta(key: String): Flow<String?>

    @Upsert
    suspend fun putMeta(row: MetaRow)

    @Query("DELETE FROM parcels")
    suspend fun clearParcels()

    @Query("DELETE FROM orders")
    suspend fun clearOrders()

    @Query("DELETE FROM meta")
    suspend fun clearMeta()

    /** A full list replaces the copy; details already fetched keep their timeline until refetched. */
    @Transaction
    suspend fun replaceParcels(rows: List<ParcelRow>) {
        val merged = rows.map { row ->
            val old = parcelNow(row.id)
            if (old != null && old.full && old.updatedAt == row.updatedAt) old else row
        }
        upsertParcels(merged)
        pruneParcels(rows.map { it.id })
    }

    @Transaction
    suspend fun replaceOrders(rows: List<OrderRow>) {
        upsertOrders(rows)
        pruneOrders(rows.map { it.id })
    }

    @Transaction
    suspend fun clearAll() {
        clearParcels()
        clearOrders()
        clearMeta()
        clearPending()
    }
}

@Database(entities = [ParcelRow::class, OrderRow::class, PendingRow::class, MetaRow::class], version = 2, exportSchema = true)
abstract class CacheDb : RoomDatabase() {
    abstract fun dao(): CacheDao

    companion object {
        fun open(context: Context): CacheDb =
            Room.databaseBuilder(context, CacheDb::class.java, "cache.db").fallbackToDestructiveMigration(true).build()
    }
}

fun Parcel.toRow(full: Boolean) = ParcelRow(
    id = id,
    json = ApiJson.encodeToString(Parcel.serializer(), this),
    updatedAt = updatedAt,
    search = listOf(title, trackingNumber, carrier, sender.orEmpty(), items.joinToString(" ") { it.title },
        orders.joinToString(" ") { it.shop + " " + it.orderNumber }).joinToString(" ").lowercase(),
    full = full,
)

fun Order.toRow() = OrderRow(
    id = id,
    json = ApiJson.encodeToString(Order.serializer(), this),
    placedAt = placedAt ?: updatedAt,
    search = listOf(title, shop, orderNumber, items.joinToString(" ") { it.title },
        parcels.joinToString(" ") { it.trackingNumber }).joinToString(" ").lowercase(),
)

fun ParcelRow.parcel(): Parcel = ApiJson.decodeFromString(Parcel.serializer(), json)
fun OrderRow.order(): Order = ApiJson.decodeFromString(Order.serializer(), json)

fun PendingRow.change(): Change = ApiJson.decodeFromString(Change.serializer(), json)
fun Change.toPending() = PendingRow(target = target, json = ApiJson.encodeToString(Change.serializer(), this))
