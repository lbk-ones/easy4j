# ej-context

注入当前 Spring 容器的 `io.github.lbkones.context.Easy4jContext`。组件按容器隔离，请求数据在同一线程的模块间共享。

## 注册与查找组件

1. 将 `AutoRegisterContext` 实现注册为 Bean，在 `registerToContext` 中调用 `context.register(instance)` 或 `context.register(name, instance)`。容器刷新后执行本地回调，成功后发布 `RegisterEvent`。失败可能重试，回调须幂等，组件由注册方释放。
2. 默认名为实现类简单名首字母小写，重名保留首个实例。自定义名称冲突会抛异常，多实例应分别命名。
3. 注册完成后再查。`context.get(type)` 先按默认名、再按唯一实现匹配。多个实现用 `context.get(name, type)`。单查缺失可能触发插件加载。
4. `getNamesOfType` 和 `getMapOfType` 按注册顺序返回主名称或组件映射副本。同一实例只计一次，仍可按别名单查。

## 托管文件

[FileStorage](src/main/java/io/github/lbkones/context/api/storage/FileStorage.java) 定义上传、查询、打开和删除契约。[ej-storage](../ej-storage/README.md) 在配置存储、主库和 Spring JDBC 后注册实现。通过 `context.get(FileStorage.class)` 获取。可选集成先检查 `context.getMapOfType(FileStorage.class)`。调用方负责鉴权和关流，仅 `PUBLIC` 返回 `/e4j/files/{id}` 固定地址。

## 请求和任务边界

- `registerThreadHash(group, key, value)` 写入，`getThreadHashValue(group, key)` 读取。传 `null` 或调用 `clearThreadHash(group, key)` 删除单项。请求最外层在 `finally` 中调用 `clearHash()`，防止线程复用时串入旧数据。
- 临时切换身份用 `ThreadEasy4jContext.isolated(() -> ...)`。同步操作从空分组开始，返回或抛异常后恢复原上下文。
- 子线程和 `TtlRunnable` 只复制两层映射，值仍共享，宜用不可变对象。已有线程池须显式启用 TTL 传递。

## 验证

[隔离测试](src/test/java/io/github/lbkones/context/ContextIsolationTest.java) 覆盖同名注册、父子容器、子线程、TTL 和嵌套异常恢复。

```text
mvn -pl :ej-context -am test "-Dtest=SingleEasy4J4jContextTest,ContextIsolationTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```
