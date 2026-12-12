package trplugins.menu.module.internal.database

import org.bukkit.entity.Player
import taboolib.common.platform.function.getDataFolder
import taboolib.module.configuration.Configuration
import taboolib.module.database.ColumnOptionSQLite
import taboolib.module.database.ColumnTypeSQLite
import taboolib.module.database.Table
import taboolib.module.database.getHost
import trplugins.menu.TrMenu
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * @Author sky
 * @Since 2020-08-14 14:46
 */
class DatabaseSQLite : Database() {

    private val host by lazy {
        val target = File(getDataFolder(), "data/${TrMenu.SETTINGS.getString("Database.Type.SQLite.file-name", "data")}.db")
        val origin = File(getDataFolder(), "data.db")

        // 迁移到新目录
        if (origin.exists() && !target.exists()) {
            origin.copyTo(target)
            origin.delete()
        }

        target.getHost()
    }

    private val table = Table(TrMenu.SETTINGS.getString("Database.Type.SQLite.table", "data")!!, host) {
        add {
            name("user")
            type(ColumnTypeSQLite.TEXT, 36) {
                options(ColumnOptionSQLite.PRIMARY_KEY)
            }
        }
        add {
            name("data")
            type(ColumnTypeSQLite.TEXT)
        }
    }

    private val dataSource = host.createDataSource()
    private val cache = ConcurrentHashMap<String, Configuration>()

    init {
        table.workspace(dataSource) { createTable(true) }.run()
    }

    override fun pull(player: Player, indexPlayer: String): Configuration {
        return cache.computeIfAbsent(indexPlayer) {
            table.workspace(dataSource) {
                select { where { "user" eq indexPlayer } }
            }.firstOrNull {
                Configuration.loadFromString(getString("data"))
            } ?: Configuration.empty()
        }
    }

    override fun push(player: Player, indexPlayer: String) {
        val file = cache[indexPlayer] ?: return
        val str = file.saveToString()
        if (table.workspace(dataSource) { select { where { "user" eq indexPlayer } } }.find()) {
            if (str.isBlank()) {
                table.workspace(dataSource) {
                    delete {
                        where {
                            "user" eq indexPlayer
                        }
                    }
                }.run()
            } else {
                table.workspace(dataSource) {
                    update {
                        set("data", str)
                        where {
                            "user" eq indexPlayer
                        }
                    }
                }.run()
            }
        } else if (str.isNotBlank()) {
            table.workspace(dataSource) {
                insert("user", "data") {
                    value(indexPlayer, str)
                }
            }.run()
        }
    }

    override fun release(player: Player, indexPlayer: String) {
        cache.remove(indexPlayer)
    }
}