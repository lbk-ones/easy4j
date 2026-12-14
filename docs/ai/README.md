# 在应用中接入 Easy4j Skill

把编码约定、版本依据和可验证的示例留在应用仓库，使 AI 在每次任务中都有同一份可核对的上下文。

## 接入

1. 将 [Easy4j Skill](../../.agents/skills/easy4j/SKILL.md) 所在的 `.agents/skills/easy4j/` 目录完整复制到应用仓库的相同路径，包含 `references/`。
2. 将 [应用约定模板](./application-agents.md) 复制为应用根目录的 `AGENTS.md`。已有同名文件时，保留应用现有约定，合并 Skill 入口和适用的编码规则。
3. 在应用自己的约定里记录实际模块入口、测试命令、常用配置前缀和业务错误码位置。选取已经通过编译的应用用例，作为相同业务场景的参考。依赖版本由 Skill 引导 AI 从目标模块的实际解析结果核对。
4. 在 Codex 中可以使用 `$easy4j` 显式调用。使用其他仓库规则入口的 AI 客户端时，让对应入口指向应用的 `AGENTS.md`，或在任务中指定 `.agents/skills/easy4j/SKILL.md`。

```text
应用仓库/
├── AGENTS.md
└── .agents/skills/easy4j/
    ├── SKILL.md
    └── references/
        ├── utilities.md
        ├── database.md
        ├── cache.md
        ├── rpc.md
        └── configuration.md
```

## 第一次任务

任选一项小改动验证接入，比如给列表查询补充按客户分组的处理。任务提示可以直接使用这段话，并把最后一句换成实际需求。

> 按 AGENTS.md 加载 Easy4j Skill。给订单列表增加按客户分组，先确认订单模块解析到的 Easy4j 版本及现有调用。完成后运行该模块的编译和相关测试。

验收时查看工具选择、空值和重复键处理、错误码、编译和测试结果。AI 在某处做错时，把经确认的规则或同类例子补回仓库，后续任务从这份版本化资料取用。

## 持续验证

使用应用现有的 CI 编译和测试作为约束。应用有明确的依赖或导入限制时，可在现有检查器中加入对应规则。升级 Easy4j 后，按新解析版本复查应用用例并运行相关测试。
