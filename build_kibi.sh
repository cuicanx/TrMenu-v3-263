#!/usr/bin/env bash
# TrMenu-v3 26.3 适配版一键构建（在 _trmenu3 目录执行：bash build_kibi.sh）
#
# 为什么需要三个后处理补丁：
#  1. env.properties：TabooLib 6.2.4 不认识 26.3，默认会自行禁用插件。
#     build.gradle.kts 里的 disableOnUnsupportedVersion=false 实测未写入产物，故这里强制替换。
#  2. XMaterial$Data.class：内置版本正则无法解析 "MC: 26.3"，等长替换常量池字符串。
#  3. plugin.yml：26.3 的 Brigadier 只执行启动期注册的命令，故把 RegisterCommands 的命令名
#     写进 plugin.yml（小写），运行时只做 setExecutor 绑定。
#
# 本机 Kotlin 2.1.0 编译器内置 JavaVersion.parse 不支持 Java 25（feature>=25 直接抛异常），
# 因此固定用 Java 21 作为 Gradle 守护进程 JVM；产物本身仍运行在服务器 Java 25 上。
set -euo pipefail
cd "$(dirname "$0")"

export JAVA_HOME="D:/java/java21"
PY="C:/Users/21724/.workbuddy/binaries/python/versions/3.13.12/python.exe"
JAR="build/libs/TrMenu-3.9.21.1.jar"
XMAT="../_ev/xmat/me/arasple/mc/trmenu/taboolib/library/xseries/XMaterial\$Data.class"

./gradlew build -x test --console=plain

"$PY" - "$JAR" <<'PYEOF'
import sys, zipfile, shutil
p = sys.argv[1]
t = p + ".tmp"
with zipfile.ZipFile(p) as zin, zipfile.ZipFile(t, "w", zipfile.ZIP_DEFLATED) as zout:
    for item in zin.infolist():
        data = zin.read(item.filename)
        if item.filename == "META-INF/taboolib/env.properties":
            data = data.replace(b"disable-on-unsupported-version=true",
                                b"disable-on-unsupported-version=false")
        zout.writestr(item, data)
shutil.move(t, p)
print("[1/3] env.properties: disable-on-unsupported-version=false")
PYEOF

"$PY" patch_xmaterial.py "$JAR" "$XMAT"
"$PY" patch_plugin_yml.py "$JAR"

md5sum "$JAR"
echo "构建完成：$JAR"
