package app.openparcels

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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
    /** True while [json] holds the current detail (timeline, prediction, route). */
    val full: Boolean,
)

/** One scan of a parcel, kept apart so the delta sync can change or delete it by its id. */
@Entity(tableName = "events", indices = [Index("parcelId")])
data class EventRow(
    @PrimaryKey val id: String,
    val parcelId: String,
    val at: String,
    /** A [HistoryEvent]. */
    val json: String,
)

@Entity(tableName = "orders")
data class OrderRow(
    @PrimaryKey val id: String,
    val json: String,
    val placedAt: String,
    val search: String,
)

/**
 * A queued [Change], sent in [seq] order. After [MAX_ATTEMPTS] failed tries it is [parked]: it
 * no longer blocks the rest, and Settings shows it with "discard".
 */
@Entity(tableName = "pending")
data class PendingRow(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    val target: String,
    val json: String,
    val attempts: Int = 0,
    val parked: Boolean = false,
    val lastError: String? = null,
)

const val MAX_ATTEMPTS = 5

@Entity(tableName = "meta")
data class MetaRow(@PrimaryKey val key: String, val value: String)

/** SQLite allows 999 variables per statement on Android 11: deletes go in chunks below that. */
const val SQL_CHUNK = 500

@Dao
interface CacheDao {
    @Query("SELECT * FROM parcels ORDER BY updatedAt DESC")
    fun parcels(): Flow<List<ParcelRow>>

    @Query("SELECT * FROM parcels WHERE id = :id")
    fun parcel(id: String): Flow<ParcelRow?>

    @Query("SELECT * FROM parcels WHERE id = :id")
    suspend fun parcelNow(id: String): ParcelRow?

    @Query("SELECT * FROM parcels WHERE id IN (:ids)")
    suspend fun parcelsNow(ids: List<String>): List<ParcelRow>

    @Query("SELECT * FROM orders ORDER BY placedAt DESC")
    fun orders(): Flow<List<OrderRow>>

    @Query("SELECT * FROM orders WHERE id = :id")
    fun order(id: String): Flow<OrderRow?>

    @Upsert
    suspend fun upsertParcels(rows: List<ParcelRow>)

    @Upsert
    suspend fun upsertOrders(rows: List<OrderRow>)

    @Query("DELETE FROM parcels WHERE id IN (:ids)")
    suspend fun deleteParcels(ids: List<String>)

    @Query("DELETE FROM orders WHERE id IN (:ids)")
    suspend fun deleteOrders(ids: List<String>)

    @Query("SELECT * FROM events WHERE parcelId IN (:parcelIds)")
    suspend fun eventsOf(parcelIds: List<String>): List<EventRow>

    @Query("SELECT DISTINCT parcelId FROM events WHERE id IN (:ids)")
    suspend fun eventParcels(ids: List<String>): List<String>

    @Upsert
    suspend fun upsertEvents(rows: List<EventRow>)

    @Query("DELETE FROM events WHERE id IN (:ids)")
    suspend fun deleteEvents(ids: List<String>)

    @Query("DELETE FROM events WHERE parcelId IN (:parcelIds)")
    suspend fun deleteEventsOf(parcelIds: List<String>)

    @Query("SELECT value FROM meta WHERE `key` = :key")
    fun meta(key: String): Flow<String?>

    @Query("SELECT value FROM meta WHERE `key` = :key")
    suspend fun metaNow(key: String): String?

    @Upsert
    suspend fun putMeta(row: MetaRow)

    @Query("SELECT * FROM pending ORDER BY seq")
    suspend fun pending(): List<PendingRow>

    @Query("SELECT * FROM pending ORDER BY seq")
    fun pendingFlow(): Flow<List<PendingRow>>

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

    @Query("SELECT * FROM orders WHERE id = :id")
    suspend fun orderNow(id: String): OrderRow?

    @Query("DELETE FROM parcels")
    suspend fun clearParcels()

    @Query("DELETE FROM orders")
    suspend fun clearOrders()

    @Query("DELETE FROM events")
    suspend fun clearEvents()

    @Query("DELETE FROM meta")
    suspend fun clearMeta()

    @Query("DELETE FROM pending")
    suspend fun clearPending()

    /** A sync from the start drops the server's data; the queue and the settings stay. */
    @Transaction
    suspend fun clearCopy() {
        clearParcels()
        clearOrders()
        clearEvents()
    }

    @Transaction
    suspend fun clearAll() {
        clearCopy()
        clearMeta()
        clearPending()
    }
}

/**
 * A parcel from the list merged with what the copy had: the list has no timeline, prediction or
 * route, so a fetched detail keeps them. Unchanged since the detail: still `full`; changed: shown
 * with the old detail parts until the detail is fetched again.
 */
fun mergeListParcel(old: ParcelRow?, listed: Parcel): ParcelRow {
    if (old == null) return listed.toRow(full = false)
    val before = runCatching { old.parcel() }.getOrNull() ?: return listed.toRow(full = false)
    val merged = listed.copy(
        timeline = listed.timeline.ifEmpty { before.timeline },
        prediction = listed.prediction ?: before.prediction.takeIf { !listed.delivered },
        courierTrack = listed.courierTrack.ifEmpty { before.courierTrack },
    )
    return merged.toRow(full = old.full && old.updatedAt == listed.updatedAt)
}

/** 2 → 3: queued changes learn attempts, parking and their last error. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE pending ADD COLUMN attempts INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE pending ADD COLUMN parked INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE pending ADD COLUMN lastError TEXT")
    }
}

/** 3 → 4: scans get their own table for the delta sync; the next sync starts from the beginning. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `events` (`id` TEXT NOT NULL, `parcelId` TEXT NOT NULL, `at` TEXT NOT NULL, `json` TEXT NOT NULL, PRIMARY KEY(`id`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_events_parcelId` ON `events` (`parcelId`)")
    }
}

@Database(entities = [ParcelRow::class, OrderRow::class, PendingRow::class, MetaRow::class, EventRow::class], version = 4, exportSchema = true)
abstract class CacheDb : RoomDatabase() {
    abstract fun dao(): CacheDao

    companion object {
        fun open(context: Context): CacheDb =
            Room.databaseBuilder(context, CacheDb::class.java, "cache.db")
                .addMigrations(MIGRATION_2_3, MIGRATION_3_4)
                // Version 1 (0.1.0) never held queued changes: only that one may start over.
                .fallbackToDestructiveMigrationFrom(true, 1)
                .build()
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
