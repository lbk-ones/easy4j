# ej-context

`easy4j.infra.context.Easy4jContext` 为框架扩展提供组件注册表和请求线程数据。在 Spring 应用中注入所属容器的 `Easy4jContext`。组件按容器隔离，同一线程内的请求数据由各模块共享。

## 注册与查找组件

- 实现 `AutoRegisterContext` 并注册为 Spring Bean，在 `registerToContext` 中调用 `context.register(instance)` 或 `context.register(name, instance)`。每个容器在自身刷新后执行本地回调，成功后发布 `RegisterEvent`。回调失败后可能重试，回调应允许重复执行。组件的释放仍由注册方负责。
- 等待注册完成再查询，避免在 Bean 构造期间依赖其他模块的注册顺序。`context.get(type)` 优先查找该类型的默认名，其次选择唯一实现。多个实现无法区分时用 `context.get(name, type)`。单项查询缺失时可能触发插件加载。
- 默认名取实现类简单名的首字母小写形式，重名保留第一个实例。自定义名称已占用会抛出异常。需要注册同一类型的多个实例时，为各实例指定不同的名称。
- `getNamesOfType` 和 `getMapOfType` 按首次注册顺序返回主名称或组件映射的副本。相同实例仅计一次，别名仍可用于单项查询。

## 请求和任务边界

在请求最外层用 `registerThreadHash(group, key, value)` 写入，通过 `getThreadHashValue(group, key)` 取回。`null` 表示删除。删除单项可用 `clearThreadHash(group, key)`。在请求结束的 `finally` 中执行 `clearHash()`，避免线程池复用时沿用上一次请求的数据。

需要临时切换身份时，可在 `ThreadEasy4jContext.isolated(() -> ...)` 中执行同步操作。内部以空分组开始，正常返回和抛出异常都会恢复调用者的上下文。新建子线程或通过 `TtlRunnable` 捕获任务时复制两层映射，组内值仍指向原对象。跨线程优先传递不可变值。已有线程池需要明确启用 TTL 传递。

## 验证

[隔离测试](src/test/java/easy4j/infra/context/ContextIsolationTest.java) 覆盖同名注册、父子容器、子线程、TTL 和嵌套异常恢复。

```text
mvn -pl :ej-context -am test "-Dtest=SingleEasy4J4jContextTest,ContextIsolationTest" "-Dsurefire.failIfNoSpecifiedTests=false"
```
