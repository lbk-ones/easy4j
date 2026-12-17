# 在应用中接入 Easy4j Skill

初始化器生成的工程已包含规则。已有工程按以下步骤接入。

## 接入

1. 把 [Easy4j Skill](../../.agents/skills/easy4j/SKILL.md) 所在目录连同 `references/` 复制到应用的 `.agents/skills/easy4j/`。
2. 将[应用约定模板](application-agents.md)保存为根目录 `AGENTS.md`。已有文件时合并规则，保留应用约定。
3. 记录模块入口、测试命令、配置前缀、业务码和已编译的示例位置。
4. Codex 中用 `$easy4j`。其他客户端指向 `AGENTS.md` 或 `.agents/skills/easy4j/SKILL.md`。

## 第一次任务

> 按 AGENTS.md 加载 Easy4j Skill。给订单列表增加按客户分组，先确认订单模块解析到的 Easy4j 版本及现有调用。完成后运行该模块的编译和相关测试。

## 持续验证

检查 API 版本、空值、重复键、业务码和测试结果。升级后用 CI 重跑应用用例，把确认过的规则和示例补回仓库。
