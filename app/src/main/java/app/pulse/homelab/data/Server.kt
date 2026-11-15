package app.pulse.homelab.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

enum class ServerType(val label: String, val defaultPort: Int, val defaultScheme: String) {
    PROXMOX("Proxmox", 8006, "https"),
    OPNSENSE("OPNsense", 443, "https"),
    TRUENAS("TrueNAS", 443, "https"),
    OTHER("Other", 443, "https");

    /** Web UI URL suggested for a new server of this type, or null when it has none. */
    fun defaultWebUrl(host: String, port: Int): String? = when {
        defaultScheme.isEmpty() || host.isBlank() -> null
        port == 443 -> "https://$host"
        else -> "$defaultScheme://$host:$port"
    }
}

@Entity(tableName = "servers")
data class Server(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val host: String,
    val type: ServerType,
    /** TCP port used when ping is unavailable or blocked. */
    val checkPort: Int,
    /** Opened in the browser when the card is tapped; blank means no web UI. */
    val webUrl: String = "",
    val sortOrder: Int = 0,
)

@Dao
interface ServerDao {
    @Query("SELECT * FROM servers ORDER BY sortOrder, name")
    fun observeAll(): Flow<List<Server>>

    @Query("SELECT * FROM servers ORDER BY sortOrder, name")
    suspend fun getAll(): List<Server>

    @Query("SELECT * FROM servers WHERE id = :id")
    suspend fun get(id: Long): Server?

    @Upsert
    suspend fun upsert(server: Server): Long

    @Delete
    suspend fun delete(server: Server)
}

@Database(entities = [Server::class], version = 1, exportSchema = true)
abstract class AppDb : RoomDatabase() {
    abstract fun servers(): ServerDao
}
