package trplugins.menu.module.internal.service

import org.bukkit.Bukkit
import org.bukkit.command.Command
import org.bukkit.command.CommandMap
import org.bukkit.command.CommandSender
import org.bukkit.command.PluginIdentifiableCommand
import org.bukkit.command.SimpleCommandMap
import org.bukkit.entity.Player
import org.bukkit.permissions.Permission
import org.bukkit.permissions.PermissionDefault
import org.bukkit.plugin.Plugin
import taboolib.common.platform.function.adaptPlayer
import trplugins.menu.TrMenu
import trplugins.menu.TrMenu.actionHandle
import trplugins.menu.api.reaction.Reactions
import trplugins.menu.module.display.MenuSession
import trplugins.menu.util.conf.Property
import java.util.Locale

/**
 * @author Arasple
 * @date 2020/7/28 15:46
 *
 * [kibi 26.3 适配] 三处问题均由 26.3 实测确认，修复分布在本文件与构建产物：
 * 1. TabooLib 6.2.4 的版本白名单止于 1.21.11；26.3 下 `disable-on-unsupported-version=true`
 *    会让插件在 LOAD 阶段自行禁用，Bukkit 虽打印 Enabling，Plugin 对象 onEnable 从不执行。
 *    → 构建时把该开关置 false（见 build.gradle.kts 注释）。
 * 2. TabooLib 内置 XMaterial 用 `MC: \d\.(\d+)` 解析版本，无法解析 "MC: 26.3"，
 *    静态初始化失败导致启用异常。→ 构建后用 patch_xmaterial.py 做等长常量替换。
 * 3. 命令注册：TabooLib command DSL 反射写 SimpleCommandMap.knownCommands；
 *    26.3 上命令在 map 中可见，但 `Bukkit.dispatchCommand` 返回 false（Brigadier 不执行）。
 *    → 命令名写入 plugin.yml，在 onEnable 只做 setExecutor/setTabCompleter 绑定；
 *      并且 26.3 会把注册名小写化而 Brigadier 区分大小写，统一用小写 label。
 */
object RegisterCommands {

    /** 已注册的命令名 → 命令实例，供重载时精确摘除（26.3 的 CommandMap 不再提供 unregister）。 */
    private val registered = mutableMapOf<String, Command>()

    private fun ofReaction(any: Any?): Reactions {
        return Reactions.ofReaction(actionHandle, Property.asAnyList(any))
    }

    /**
     * TrMenu 的编译期 Bukkit API 版本较旧（无 Server#getCommandMap），
     * 但 Leaf/Paper 26.3 运行期一定存在，故用反射解析；不引入版本更高的编译依赖。
     */
    private fun resolveCommandMap(): CommandMap? = runCatching {
        val server = Bukkit.getServer()
        server.javaClass.getMethod("getCommandMap").invoke(server) as CommandMap
    }.getOrElse {
        Bukkit.getLogger().warning("[TrMenu] 无法获取 CommandMap：${it.javaClass.simpleName}: ${it.message}")
        null
    }

    fun load() {
        val commandMap = resolveCommandMap() ?: return

        // 1. 摘除上一轮注册的命令（含别名），避免重载后残留旧闭包
        unregisterPrevious(commandMap)

        val section = TrMenu.SETTINGS.getConfigurationSection("RegisterCommands") ?: run {
            syncCommandTrees()
            return
        }

        for (main in section.getKeys(false)) {
            val section = section.getConfigurationSection(main) ?: continue
            // 26.3 下 Bukkit 会把命令名小写化，而 Brigadier 区分大小写；统一按小写注册/调用。
            val label = main.lowercase(Locale.ROOT)
            val argument = section.getConfigurationSection("arguments")
            val reactions = ofReaction(section["execute"])
            val permission = section["permission"]?.toString()
            val subReactions = linkedMapOf<String, Reactions>()
            argument?.getKeys(false)?.forEach {
                subReactions[it] = ofReaction(argument[it])
            }

            val command = MenuCommand(
                name = label,
                aliases = section.getStringList("aliases").map { it.lowercase(Locale.ROOT) },
                permission = permission,
                subArguments = { subReactions.keys.toList() },
                executor = { player, args ->
                    val session = MenuSession.getSession(player)
                    if (args.isEmpty()) {
                        // 无参数：根动作，清空本次参数
                        session.arguments = arrayOf()
                        reactions.eval(adaptPlayer(player))
                    } else {
                        // 有参数：命中 arguments 子项则执行；未命中静默忽略（与原 DSL 行为一致）
                        subReactions[args[0]]?.let { reaction ->
                            if (args.size > 1) {
                                session.arguments = args.drop(1).toTypedArray()
                            }
                            reaction.eval(adaptPlayer(player))
                        }
                    }
                }
            )

            // 26.3 实测：onEnable 阶段直接写 CommandMap，map 里查得到但 dispatchCommand 返回 false，
            // Paper 的分发器只纳入启动期（plugin.yml / LifecycleEvents.COMMANDS）注册的命令。
            // 所以 plugin.yml 声明过的命令只绑定 executor；未声明的动态名仍尝试 map 注册作为兜底。
            val declared = Bukkit.getPluginCommand(label)
            if (declared != null) {
                declared.setExecutor { sender, _, _, args -> command.execute(sender, label, args) }
                declared.setTabCompleter { sender, _, _, args -> command.tabComplete(sender, label, args) }
                registered[label] = declared
            } else if (commandMap.register("trmenu", command)) {
                registered[label] = command
                command.aliases.forEach { registered[it] = command }
            } else {
                Bukkit.getLogger().warning("[TrMenu] 命令 /$label 注册失败（可能与原版或其他插件命令冲突）")
            }
        }

        syncCommandTrees()
    }

    /**
     * 编译期 Bukkit API 里 knownCommands 是 protected 且无公开 getter，
     * 运行期（Leaf/Paper 26.3）既有 getKnownCommands() 也有该字段，统一用反射读取。
     */
    private fun knownCommandsOf(commandMap: CommandMap): MutableMap<String, Command>? {
        return runCatching {
            commandMap.javaClass.getMethod("getKnownCommands").invoke(commandMap) as MutableMap<String, Command>
        }.getOrElse {
            runCatching {
                val field = commandMap.javaClass.getDeclaredField("knownCommands")
                field.isAccessible = true
                @Suppress("UNCHECKED_CAST")
                field.get(commandMap) as MutableMap<String, Command>
            }.getOrNull()
        }
    }

    /** 26.3 的 [CommandMap] 已无 unregister，只能按身份从 knownCommands 中摘除。 */
    private fun unregisterPrevious(commandMap: CommandMap) {
        if (registered.isEmpty()) return
        val known = knownCommandsOf(commandMap)
        if (known == null) {
            registered.clear()
            return
        }
        registered.forEach { (label, command) ->
            runCatching {
                // 只摘除仍指向我们自己的键，避免误删后来被他人接管的同名命令
                if (known[label] === command) {
                    known.remove(label)
                }
            }
        }
        registered.clear()
    }

    /**
     * 延迟同步命令树到在线玩家。
     * Paper 的命令树同步会在异步线程遍历，立即调用可能与正在进行的发包冲突，故延后 1 tick。
     */
    private fun syncCommandTrees() {
        runCatching {
            Bukkit.getScheduler().runTaskLater(TrMenu.plugin, Runnable {
                runCatching { Bukkit.getOnlinePlayers().forEach { it.updateCommands() } }
            }, 1L)
        }
    }

    /**
     * 轻量命令实现：不再经过 TabooLib 的 CommandStructure，语义对齐原 RegisterCommands：
     * 仅玩家可用、无参数执行根动作、首参命中子项执行子动作、Tab 补全子项名。
     */
    private class MenuCommand(
        name: String,
        aliases: List<String>,
        permission: String?,
        private val subArguments: () -> List<String>,
        private val executor: (Player, Array<out String>) -> Unit
    ) : Command(name, "TrMenu command: $name", "/$name", ArrayList(aliases)), PluginIdentifiableCommand {

        init {
            if (!permission.isNullOrEmpty()) {
                setPermission(permission)
                registerPermissionNode(permission)
            }
        }

        override fun execute(sender: CommandSender, commandLabel: String, args: Array<out String>): Boolean {
            if (!testPermission(sender)) {
                return true
            }
            // 菜单只对玩家开放；控制台给出明确提示（原 DSL 对控制台静默失败，排障时无法区分"未注册"）
            if (sender !is Player) {
                sender.sendMessage("§c[TrMenu] 该命令仅玩家可用")
                return true
            }
            return try {
                executor(sender, args)
                true
            } catch (t: Throwable) {
                Bukkit.getLogger().warning("[TrMenu] 命令 /$name 执行异常：$t")
                t.printStackTrace()
                true
            }
        }

        override fun tabComplete(sender: CommandSender, alias: String, args: Array<out String>): MutableList<String> {
            if (sender !is Player || args.size > 1) {
                return mutableListOf()
            }
            val prefix = if (args.isEmpty()) "" else args[0]
            return subArguments()
                .filter { it.startsWith(prefix, ignoreCase = true) }
                .toMutableList()
        }

        override fun getPlugin(): Plugin = TrMenu.plugin

        private fun registerPermissionNode(permission: String) {
            runCatching {
                if (Bukkit.getPluginManager().getPermission(permission) == null) {
                    Bukkit.getPluginManager().addPermission(Permission(permission, PermissionDefault.FALSE))
                }
            }
        }
    }
}
