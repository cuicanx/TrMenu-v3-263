rootProject.name = "TrMenu"

include(
    ":common",

    ":api:receptacle",
    ":api:action",

    ":module:database",
    ":module:migrate",

    // :plugin 放最后：它 taboo(project(...)) 依赖上面所有子模块，
    // 先评估被依赖模块可避开 TabooLib 2.0.40 在递归配置时的 afterEvaluate 冲突。
    ":plugin",
)