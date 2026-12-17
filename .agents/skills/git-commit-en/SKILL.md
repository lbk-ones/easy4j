---
name: git-commit-en
description: 用户要求生成或改写英文 Git 提交信息、提交标题或 English commit message 时使用。仅起草英文文案。
---

# 英文 Git 提交信息

1. 优先使用用户给出的差异、描述或指定范围。未指定时查看 `git status --short` 和 `git diff --cached`。有暂存变更时只总结暂存内容，否则查看 `git diff` 和相关未跟踪文件。没有变更或描述时简短说明缺少内容，不猜测。
2. 按主要变更选择 `feat`、`fix`、`refactor`、`docs`、`test`、`build` 或 `chore` 等类型。范围沿用仓库的模块简称，跨模块且无共同范围时省略括号。概括实际效果，避免罗列文件或声称未经验证的结果。
3. 默认只输出一行 `type(scope): 摘要`。用英文祈使句，动词原形小写开头，整行尽量不超过 72 个字符。不加句末标点、引号、代码块或解释。用户指定格式时遵从其要求。仅生成文案，不暂存、不提交。

示例：`docs(base): explain how to read and extend configuration`
