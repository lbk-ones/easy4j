# 动态 DDL

适用 MySQL、PostgreSQL、H2、Db2、Oracle、SQL Server 等数据库。

- `DynamicDDL` 按 Java 类或模型生成并执行 DDL。表不存在时创建，已有表只补列，不修改原字段。
- 可查询表、字段与索引元数据，复制选定表结构或转换数据库方言。
- 动态查询传入 `schema`、`tableName`、`whereBuild` 和 `dataSource`，支持全列、指定列、条件及分页。

## MySQL 建表模板

```text
CREATE [TEMPORARY] TABLE [IF NOT EXISTS] 表名 (
    字段1 数据类型 [约束1] [约束2],
    字段2 数据类型 [约束1] [约束2],
    ...,
    [PRIMARY KEY (字段名1, ...)],
    [FOREIGN KEY (字段名) REFERENCES 关联表(关联字段) ON DELETE 操作 ON UPDATE 操作],
    [INDEX 索引名 (字段名1, ...)]
) COMMENT '表注释'
  ENGINE=存储引擎
  DEFAULT CHARSET=字符集
  [PARTITION BY ...];
```

## 通用建表模板（按目标方言调整）

```text
CREATE TABLE 模式名.表名 (
    字段1 标准数据类型 NOT NULL,
    字段2 标准数据类型 NOT NULL,
    字段3 标准数据类型 NULL,
    字段4 标准数据类型 DEFAULT 标准默认值,
    字段5 标准数据类型 CHECK (字段5 > 0),  -- 列级检查约束
    CONSTRAINT 主键约束名 PRIMARY KEY (字段1),
    CONSTRAINT 唯一约束名 UNIQUE (字段2),
    CONSTRAINT 检查约束名 CHECK (字段3 IN ('值1', '值2')),
    CONSTRAINT 外键约束名 FOREIGN KEY (字段4)
        REFERENCES 关联表名(关联字段)
        ON DELETE CASCADE  -- 级联删除（标准支持的操作）
        ON UPDATE RESTRICT  -- 限制更新（标准支持的操作）
);

COMMENT ON TABLE 模式名.表名 IS '表的功能描述信息';
COMMENT ON COLUMN 模式名.表名.字段1 IS '字段1的详细说明';
```
