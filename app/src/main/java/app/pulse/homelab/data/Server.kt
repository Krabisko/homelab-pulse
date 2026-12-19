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
enum class Connector(val label: String, val defaultPort: Int, val needsToken: Boolean, val tokenHint: String, val https: Boolean = false, val tokenExample: String = "") {
    PIHOLE("Pi-hole", 80, true, "Password or app password (v6) or API token (v5)"),
    JELLYFIN("Jellyfin", 8096, true, "API key (Dashboard → API Keys)"),
    PLEX("Plex", 32400, true, "X-Plex-Token"),
    HOME_ASSISTANT("Home Assistant", 8123, true, "Long-lived access token"),
    SONARR("Sonarr", 8989, true, "API key (Settings → General)"),
    RADARR("Radarr", 7878, true, "API key (Settings → General)"),
    NUT("UPS (NUT)", 3493, false, ""),
    PROXMOX("Proxmox", 8006, true, "Write it as user@realm!token-name=secret: the user, !, the token's name, =, then the secret. Give the user and the token the PVEAuditor role (PVEVMUser too for the power buttons).", https = true, tokenExample = "pulse@pve!phone=<secret>"),
    OPNSENSE("OPNsense", 443, true, "Write it as key:secret: the two values from the downloaded key file joined by a colon. Leave out the key= and secret= labels.", https = true, tokenExample = "<key>:<secret>"),
    TRUENAS("TrueNAS", 443, true, "Paste the whole API key. It starts with the key's own number and a dash (1-…, 2-…). Use a user with the Readonly Admin role.", https = true, tokenExample = "1-<key>");

    /** Why [token] cannot be right for this service, or null when it looks fine (or is empty). It only checks the shape, not whether the service accepts it. */
    fun tokenProblem(token: String): String? {
        val t = token.trim()
        if (t.isEmpty()) return null
        return when (this) {
            PROXMOX -> if (Regex("""[^@!=\s]+@[^!=\s]+![^=\s]+=\S+""").matches(t)) null else "Use user@realm!token-name=secret, for example pulse@pve!phone=<secret>"
            OPNSENSE -> when {
                t.startsWith("key=", true) || "secret=" in t -> "Leave out the key= and secret= labels: use <key>:<secret>"
                t.count { it == ':' } != 1 || t.startsWith(":") || t.endsWith(":") -> "Use <key>:<secret>, the two values joined by one colon"
                else -> null
            }
            TRUENAS -> if (Regex("""\d+-\S+""").matches(t)) null else "It starts with a number and a dash, like 1-…"
            else -> null
        }
    }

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
    /** The [Lab] (homelab) this machine belongs to; 1 is the first lab, where everything lived before labs existed. */
    @ColumnInfo(defaultValue = "1") val homelabId: Long = 1,
) {
    val canWake get() = mac.isNotBlank()
    val canSuspend get() = canWake && sshUser.isNotBlank()
    /** Lock and log out need no MAC, only the SSH user of the PC setup script. */
    val canControlSession get() = sshUser.isNotBlank()
}

@Dao
interface ServerDao {
    @Query("SELECT * FROM servers ORDER BY sortOrder, name")
    fun observeAll(): Flow<List<Server>>

    @Query("SELECT * FROM servers ORDER BY sortOrder, name")
    suspend fun getAll(): List<Server>

    @Query("SELECT * FROM servers WHERE homelabId = :labId ORDER BY sortOrder, name")
    fun observeLab(labId: Long): Flow<List<Server>>

    @Query("SELECT * FROM servers WHERE homelabId = :labId ORDER BY sortOrder, name")
    suspend fun getLab(labId: Long): List<Server>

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

/**
 * A homelab: its own network, so its own title, wake relay and broadcast address. Machines point at one by [Server.homelabId].
 * Only the active lab is checked and shown; settings read through [SettingsRepository] already carry the active lab's values.
 */
@Serializable
@Entity(tableName = "labs")
data class Lab(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(defaultValue = "") val wolBroadcast: String = "",
    @ColumnInfo(defaultValue = "9") val wolPort: Int = 9,
    @ColumnInfo(defaultValue = "") val relayHost: String = "",
    @ColumnInfo(defaultValue = "pulsewake") val relaySshUser: String = "pulsewake",
    @ColumnInfo(defaultValue = "22") val relaySshPort: Int = 22,
    @ColumnInfo(defaultValue = "vmbr0") val relayNic: String = "vmbr0",
    @ColumnInfo(defaultValue = "AUTO") val wakeMethod: String = "AUTO",
    @ColumnInfo(defaultValue = "0") val tileServerId: Long = 0,
)

@Dao
interface LabDao {
    @Query("SELECT * FROM labs ORDER BY id")
    fun observeAll(): Flow<List<Lab>>

    @Query("SELECT * FROM labs ORDER BY id")
    suspend fun getAll(): List<Lab>

    @Query("SELECT * FROM labs WHERE id = :id")
    suspend fun get(id: Long): Lab?

    @Query("SELECT * FROM labs WHERE id = :id")
    fun observe(id: Long): Flow<Lab?>

    @Upsert
    suspend fun upsert(lab: Lab): Long

    @Upsert
    suspend fun upsertAll(labs: List<Lab>)

    @Query("DELETE FROM labs WHERE id = :id")
    suspend fun delete(id: Long)
}

/** 8 to 9: the labs table, with lab 1 holding everything that existed before. Its settings are copied over on first start (see SettingsRepository). */
val MIGRATION_8_9 = object : androidx.room.migration.Migration(8, 9) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `labs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `wolBroadcast` TEXT NOT NULL DEFAULT '', `wolPort` INTEGER NOT NULL DEFAULT 9, `relayHost` TEXT NOT NULL DEFAULT '', `relaySshUser` TEXT NOT NULL DEFAULT 'pulsewake', `relaySshPort` INTEGER NOT NULL DEFAULT 22, `relayNic` TEXT NOT NULL DEFAULT 'vmbr0', `wakeMethod` TEXT NOT NULL DEFAULT 'AUTO', `tileServerId` INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("INSERT INTO `labs` (`id`, `name`) VALUES (1, 'Homelab')")
        db.execSQL("ALTER TABLE `servers` ADD COLUMN `homelabId` INTEGER NOT NULL DEFAULT 1")
    }
}

@Database(entities = [Server::class, Check::class, Lab::class], version = 9, exportSchema = true, autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8)])
abstract class AppDb : RoomDatabase() {
    abstract fun servers(): ServerDao
    abstract fun checks(): CheckDao
    abstract fun labs(): LabDao
}
