# -*- coding: utf-8 -*-
"""为 Leaf/Paper 26.3 修补 TabooLib 6.2.4 内置的 XMaterial 版本解析。

问题：XMaterial$Data.<clinit> 用正则 `MC: \\d\\.(\\d+)` 从
      "26.3-39-dde98e9 (MC: 26.3)" 中解析版本，匹配失败会抛
      IllegalArgumentException 并连带 TrMenu 启用失败（Bukkit 直接 disable 插件）。

修补：把常量池中的正则替换为等长的 `MC: (\\d+)\\..*`，捕获 26.3 的主版本 26。
      XMaterial.supports(n) 只做 `VERSION >= n`，因此 26 可正常替代旧的 21。
      等长替换只改 CONSTANT_Utf8 的内容，不改 class 文件结构，安全可控。

用法：python patch_xmaterial.py <TrMenu-*.jar> [xmaterial-class-file]
      第二步参数可选：传入从 platform-bukkit-impl jar 提取的 XMaterial$Data.class，
      脚本会把它打进插件 jar（TabooLib 关闭隔离类加载器，插件 jar 优先加载）。
"""
import os
import shutil
import sys
import zipfile

OLD = b"MC: \\d\\.(\\d+)"          # 13 bytes
NEW = b"MC: (\\d+)\\..*"          # 13 bytes, same length
ENTRY = "me/arasple/mc/trmenu/taboolib/library/xseries/XMaterial$Data.class"


def patch_class(data: bytes) -> bytes:
    count = data.count(OLD)
    if count != 1:
        raise SystemExit("expect exactly one version regex in XMaterial$Data, found %d" % count)
    if len(OLD) != len(NEW):
        raise SystemExit("regex length mismatch")
    return data.replace(OLD, NEW)


def main() -> None:
    if len(sys.argv) < 2:
        raise SystemExit("usage: patch_xmaterial.py <jar> [XMaterial$Data.class]")
    jar = sys.argv[1]
    tmp = jar + ".tmp"

    source_class = None
    if len(sys.argv) > 2:
        with open(sys.argv[2], "rb") as f:
            source_class = patch_class(f.read())

    with zipfile.ZipFile(jar) as zin, zipfile.ZipFile(tmp, "w", zipfile.ZIP_DEFLATED) as zout:
        found = False
        for item in zin.infolist():
            data = zin.read(item.filename)
            if item.filename == ENTRY:
                data = patch_class(data)
                found = True
            zout.writestr(item, data)
        if source_class is not None:
            if not found:
                zout.writestr(ENTRY, source_class)
                found = True
    if not found:
        os.remove(tmp)
        raise SystemExit("XMaterial$Data.class not found; pass the class file as 2nd arg")
    shutil.move(tmp, jar)

    with zipfile.ZipFile(jar) as z:
        data = z.read(ENTRY)
    print("patched:", jar)
    print("regex present:", NEW in data, "| old regex gone:", OLD not in data)


if __name__ == "__main__":
    main()
