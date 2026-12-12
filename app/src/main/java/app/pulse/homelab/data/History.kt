package app.pulse.homelab.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query

/** One recorded reachability sample for a machine. Kept for 30 days. */
@Entity(tableName = "checks", indices = [Index("serverId", "at")])
data class Check(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val serverId: Long,
    val at: Long,
    val up: Boolean,
)

@Dao
interface CheckDao {
    @Query("SELECT * FROM checks WHERE serverId = :serverId AND at >= :since ORDER BY at")
    suspend fun since(serverId: Long, since: Long): List<Check>

    @Query("SELECT * FROM checks WHERE at >= :since ORDER BY at")
    suspend fun all(since: Long): List<Check>

    @Query("SELECT * FROM checks WHERE serverId = :serverId ORDER BY at DESC LIMIT 1")
    suspend fun last(serverId: Long): Check?

    @androidx.room.Insert
    suspend fun insert(check: Check)

    @Query("DELETE FROM checks WHERE at < :before")
    suspend fun prune(before: Long)

    @Query("DELETE FROM checks WHERE serverId = :serverId")
    suspend fun deleteFor(serverId: Long)
}

/** A stretch of down samples; [end] is null while the machine is still down. */
data class Incident(val start: Long, val end: Long?)

object History {
    const val KEEP_MS = 30L * 24 * 3600 * 1000
    /** Foreground polling is every 30 s; one row per 5 min (or per change) is plenty. */
    const val MIN_GAP_MS = 5L * 60 * 1000

    /** Share of samples since [since] that were up, as 0..100; null when there are none. */
    fun uptimePct(rows: List<Check>, since: Long): Double? =
        rows.filter { it.at >= since }.takeIf { it.isNotEmpty() }?.let { r -> 100.0 * r.count { it.up } / r.size }

    /** [rows] oldest first. An incident starts at its first down sample and ends at the next up sample. */
    fun incidents(rows: List<Check>): List<Incident> {
        val out = mutableListOf<Incident>()
        var start: Long? = null
        for (r in rows) {
            if (!r.up && start == null) start = r.at
            else if (r.up && start != null) { out += Incident(start, r.at); start = null }
        }
        start?.let { out += Incident(it, null) }
        return out
    }
}
