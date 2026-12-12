package app.pulse.homelab.data

import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/** Dashboard section a machine type belongs to. */
enum class Category(val label: String) {
    COMPUTER("Computers"), NODE("Nodes"), SERVER("Servers"), VIRTUAL("VMs and containers"), NETWORK("Network"),
}

// Names are stored in the database: rename labels freely, never the constants.
enum class ServerType(val label: String, val defaultPort: Int, val defaultScheme: String, val category: Category) {
    DESKTOP("Desktop", 22, "", Category.COMPUTER),
    LAPTOP("Laptop", 22, "", Category.COMPUTER),
    PROXMOX("Proxmox", 8006, "https", Category.NODE),
    TRUENAS("TrueNAS", 443, "https", Category.SERVER),
    RASPBERRY_PI("Raspberry Pi", 22, "", Category.SERVER),
    HOME_ASSISTANT("Home Assistant", 8123, "http", Category.SERVER),
    MEDIA("Media server", 8096, "http", Category.SERVER),
    VM("VM", 22, "", Category.VIRTUAL),
    CONTAINER("Container", 22, "", Category.VIRTUAL),
    OPNSENSE("OPNsense", 443, "https", Category.NETWORK),
    DNS("DNS / ad-block", 80, "http", Category.NETWORK),
    OTHER("Other", 443, "https", Category.SERVER);

    /** Web UI URL suggested for a new server of this type, or null when it has none. */
    fun defaultWebUrl(host: String, port: Int): String? = when {
        host.isBlank() -> null
        port == 443 -> "https://$host"
        port == 80 -> "http://$host"
        defaultScheme.isEmpty() -> null
        else -> "$defaultScheme://$host:$port"
    }
}

/** Services Pulse can read one status line from. Names are stored in the database. */
enum class Connector(val label: String, val defaultPort: Int, val needsToken: Boolean, val tokenHint: String, val https: Boolean = false) {
    PIHOLE("Pi-hole", 80, true, "Password or app password (v6) or API token (v5)"),
    JELLYFIN("Jellyfin", 8096, true, "API key (Dashboard → API Keys)"),
    PLEX("Plex", 32400, true, "X-Plex-Token"),
    HOME_ASSISTANT("Home Assistant", 8123, true, "Long-lived access token"),
    SONARR("Sonarr", 8989, true, "API key (Settings → General)"),
    RADARR("Radarr", 7878, true, "API key (Settings → General)"),
    NUT("UPS (NUT)", 3493, false, ""),
    PROXMOX("Proxmox", 8006, true, "API token as user@pam!name=secret (role PVEAuditor, plus PVEVMUser to use power buttons)", https = true),
    OPNSENSE("OPNsense", 443, true, "API key and secret as key:secret (System → Access → Users)", https = true),
    TRUENAS("TrueNAS", 443, true, "API key (read-only admin role)", https = true);

    companion object { fun fromName(n: String) = entries.firstOrNull { it.name == n } }
}

@Serializable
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
    /** Wake-on-LAN MAC in AA:BB:CC:DD:EE:FF form; blank means it can't be woken. */
    @ColumnInfo(defaultValue = "") val mac: String = "",
    /** SSH user for stats and suspend (pulsesleep on a PC, pulsewake on the relay); blank means none. */
    @ColumnInfo(defaultValue = "") val sshUser: String = "",
    @ColumnInfo(defaultValue = "22") val sshPort: Int = 22,
    /** The host this machine runs on (a VM under Proxmox); null for none. Only one level is shown. */
    val parentId: Long? = null,
    /** Notify when this machine stays down (needs a working network path, see CheckWorker). */
    @ColumnInfo(defaultValue = "0") val alert: Boolean = false,
    /** Free text shown on the card, e.g. "Ryzen 5 5600 · 32 GB · 1 TB NVMe". */
    @ColumnInfo(defaultValue = "") val specs: String = "",
    /** A [Connector] name, or blank for none. The token is kept in [SecretStore], never here or in backups. */
    @ColumnInfo(defaultValue = "") val connector: String = "",
    /** Service base URL such as http://192.168.1.4:8096; blank means http://host:default port. */
    @ColumnInfo(defaultValue = "") val connectorUrl: String = "",
    /** Your own login for "Open terminal" (Termux or another SSH app). Pulse keeps no password or key for it. */
    @ColumnInfo(defaultValue = "") val termUser: String = "",
    /** The actions script is set up on this machine: show the Actions button. Uses [sshUser]. */
    @ColumnInfo(defaultValue = "0") val actions: Boolean = false,
    /** Used for checks and stats when [host] (the home address) does not answer, e.g. the WireGuard IP. Blank means none. */
    @ColumnInfo(defaultValue = "") val altHost: String = "",
) {
    val canWake get() = mac.isNotBlank()
    val canSuspend get() = canWake && sshUser.isNotBlank()
}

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

    @Query("UPDATE servers SET specs = :specs WHERE id = :id AND specs = ''")
    suspend fun setSpecsIfBlank(id: Long, specs: String)

    @Upsert
    suspend fun upsertAll(servers: List<Server>)

    @Delete
    suspend fun delete(server: Server)
}

@Database(entities = [Server::class, Check::class], version = 8, exportSchema = true, autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8)])
abstract class AppDb : RoomDatabase() {
    abstract fun servers(): ServerDao
    abstract fun checks(): CheckDao
}
