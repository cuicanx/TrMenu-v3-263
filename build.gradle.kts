import io.izzel.taboolib.gradle.*
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    java
    idea
    kotlin("jvm") version "2.3.0"
    // [kibi 26.x 真适配] 2.0.40 起支持 NMSProxyPackager（PR #43），
    // 会把 @NMSProxy / nmsProxy 实现类写入 META-INF/taboolib/nms-proxy/index，
    // 供 6.3 在 26.x 做运行时 NMS 译名转译。2.0.27 无此能力。
    id("io.izzel.taboolib") version "2.0.40"
}

// 这段。一言难尽，但我不想动 (依托)
tasks.build {
    doLast {
        val plugin = project(":plugin")
        val file =
            file("${plugin.layout.buildDirectory.get()}/libs").listFiles()?.find { it.endsWith("plugin-$version.jar") }

        file?.copyTo(file("${project.layout.buildDirectory.get()}/libs/${project.name}-$version.jar"), true)
    }
    dependsOn(project(":plugin").tasks.build)
}
tasks.taboolibBuildApi {
    doLast {
        val plugin = project(":plugin")
        val file =
            file("${plugin.layout.buildDirectory.get()}/libs").listFiles()?.find { it.endsWith("plugin-$version-api.jar") }

        file?.copyTo(file("${project.layout.buildDirectory.get()}/libs/${project.name}-$version-api.jar"), true)
    }
}

subprojects {

    apply<JavaPlugin>()
    apply(plugin = "idea")
    apply(plugin = "io.izzel.taboolib")
    apply(plugin = "org.jetbrains.kotlin.jvm")

    idea {
        module {
            isDownloadJavadoc = true
            isDownloadSources = true
        }
    }

    taboolib {
        env {
            install(
                Basic,
                Bukkit,
                BukkitHook,
                BukkitNMS,
                BukkitNMSUtil,
                BukkitUI,
                BukkitUtil,
                CommandHelper,
                Database,
                AlkaidRedis,
                BukkitFakeOp,
                DatabasePlayer,
                I18n,
                JavaScript,
                Jexl,
                Kether,
                Metrics,
                MinecraftChat,
                XSeries,
                PtcObject
            )
            // 优先国内镜像；主仓库不可用时可切回官方源。
            repoTabooLib = "https://repo.yunclink.com/repository/releases"
            disableOnSkippedVersion = false
            // 6.3 已把 26.2/26.3 纳入支持列表，无需再靠 false 强开；
            // 保留 false 作为兜底，避免个别小版本被跳过导致整个插件被禁用。
            disableOnUnsupportedVersion = false
        }
        version {
            // [kibi 26.x 真适配] 6.3.0-8f586e4 含 PR #733「修复nms旧版本转译到26.2」
            // 与 PR #714「修复 Mojang 运行时类名转译」，是 legacy NMS 代码在 26.x 可用的最低版本。
            taboolib = "6.3.0-8f586e4"
            coroutines = null
        }
    }

    repositories {
        // 国内防屏蔽服务器（优先镜像源）
        maven("https://repo.yunclink.com/repository/releases") { isAllowInsecureProtocol = true }
        maven("https://maven.aliyun.com/repository/public")
        maven("https://mirrors.cloud.tencent.com/nexus/repository/maven-public/")
        mavenCentral()
        maven("https://hub.spigotmc.org/nexus/content/groups/public/")
//        maven("http://sacredcraft.cn:8081/repository/releases") { isAllowInsecureProtocol = true }
        maven("https://repo.codemc.io/repository/nms/")
        maven("https://hub.spigotmc.org/nexus/content/groups/public/")
        maven("https://repo.opencollab.dev/main/")
    }

    dependencies {
        compileOnly(kotlin("stdlib"))
    }

    tasks.withType<JavaCompile> {
        options.encoding = "UTF-8"
    }

    tasks.withType<KotlinCompile>().configureEach {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_1_8)
            freeCompilerArgs.addAll(listOf("-Xskip-prerelease-check", "-Xallow-unstable-dependencies"))
        }
    }

    // Java 版本设置
    configure<JavaPluginExtension> {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

}
