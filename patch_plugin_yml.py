# -*- coding: utf-8 -*-
"""把 settings.yml 的 RegisterCommands 命令名写进 plugin.yml 的 commands 节。

Leaf/Paper 26.3 实测：onEnable 阶段直接写 CommandMap 只能让 map 查到，
Bukkit.dispatchCommand 仍返回 false（分发器只认启动期注册的命令）。
plugin.yml 声明的命令由 Bukkit 在启动时注册，Paper 会纳入 Brigadier 分发器，
因此把动态命令对应的固定名字写进 plugin.yml，再由 RegisterCommands 绑定 executor。

用法：python patch_plugin_yml.py <TrMenu-*.jar>
"""
import shutil
import sys
import zipfile


def registered_commands(settings: str):
    names = []
    inside = False
    for line in settings.splitlines():
        if line.startswith("RegisterCommands:"):
            inside = True
            continue
        if not inside:
            continue
        if not line.strip():
            continue
        indent = len(line) - len(line.lstrip(" "))
        if indent == 0:
            break
        if indent == 2 and line.rstrip().endswith(":"):
            names.append(line.strip()[:-1])
    return names


def main() -> None:
    if len(sys.argv) < 2:
        raise SystemExit("usage: patch_plugin_yml.py <jar>")
    jar = sys.argv[1]
    tmp = jar + ".tmp"

    with zipfile.ZipFile(jar) as z:
        settings = z.read("settings.yml").decode("utf-8")
        plugin_yml = z.read("plugin.yml").decode("utf-8")
    names = registered_commands(settings)
    if not names:
        raise SystemExit("no RegisterCommands found in settings.yml")
    if "\ncommands:" in plugin_yml:
        print("plugin.yml already has commands section; skip")
        return

    # 26.3 会把 plugin.yml 中的命令名小写化；这里直接写小写，保持与实际 label 一致。
    extra = "\ncommands:\n" + "".join(
        "  %s:\n    description: TrMenu menu command\n    usage: /%s [argument]\n" % (n.lower(), n)
        for n in names
    )
    with zipfile.ZipFile(jar) as zin, zipfile.ZipFile(tmp, "w", zipfile.ZIP_DEFLATED) as zout:
        for item in zin.infolist():
            data = zin.read(item.filename)
            if item.filename == "plugin.yml":
                data = (plugin_yml.rstrip() + "\n" + extra).encode("utf-8")
            zout.writestr(item, data)
    shutil.move(tmp, jar)
    print("patched commands:", names)


if __name__ == "__main__":
    main()
