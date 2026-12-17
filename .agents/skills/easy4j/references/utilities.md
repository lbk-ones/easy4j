# 常用工具

表中的相对包名以 `io.github.lbkones.pure` 开头。导入和方法签名以应用当前解析的版本为准。看到同名工具时核对全限定类名。

| 场景 | 优先查找 | 核对项 |
| --- | --- | --- |
| 集合分组、筛选、索引 | `collection.ListTs`、`ListTs.toMap` | 空元素、空键、重复键、遍历顺序和副本语义 |
| Guava 风格集合操作 | `collection.Lists`、`Maps`、`Sets` | 实时视图、只读快照、返回类型 |
| 字符串与分隔符 | `text.StrUtil`、`SP` | 字面拆分、正则拆分、空值及空字段 |
| 类之间的拷贝 | [MapStruct 映射](application.md#对象映射)，仅在无法实现时用 `bean.BeanUtil` | 字段白名单、空值覆盖、注解处理器生成结果 |
| 类型转换和反射 | `bean.Convert`、`bean.ReflectUtil` | 目标类型、转换失败策略、成员可见性 |
| 日期、时间与耗时 | `time.DateUtil`、`LocalDateTimeUtil`、`SystemClock` | 时区和精度，时间戳使用墙钟，耗时使用单调时钟 |
| 通用断言与业务校验 | `core.Assert`、`easy4j.infra.common.header.CheckUtils` | 条件触发方向、异常类型及业务错误码 |
| Spring 容器 | `spring.SpringUtil` | 应用 Bean 优先构造器注入，静态查找前确认容器已绑定 |
| 线程、执行器和停机钩子 | `concurrent.Easy4jThreads` | 生命周期、线程属性、队列、拒绝策略及关闭 |
| 树构建与查询 | `tree.TreeUtil` | 根标识、排序、孤立节点和重复标识 |
| 连接简写 | `net.ConnectionString` | `parse` 后使用 `url()`、`username()`、`password()`，`withDefaults` 仅补齐缺失凭据 |
| JDBC 产品、驱动与校验语句 | `jdbc.SqlType.resolve` | 直接传原始 JDBC 地址，保留包装协议或同一产品的专用驱动 |
| HTTP、流和 JDBC | `net.HttpUtil`、`io.IoUtil`、`jdbc.JdbcResultUtil` | 超时、编码、游标位置及资源关闭 |
| 加解密 | `crypto.SecureUtil`、`DigestUtil`、`KeyUtil` | 应用已有算法和协议、密钥来源、可选 Provider |

参考源码的 `concurrent.NamedThreadFactory` 在构造时读取 `Easy4jThreads` 的 JVM 开关 `-Deasy4j.virtual-threads.enable=true`。支持虚拟线程的 JVM 启用后创建命名虚拟线程，否则按传入的线程组和守护属性创建平台线程。需要固定使用平台线程属性的组件可调用 `NamedThreadFactory.platform(prefix, group, daemon, handler)`。

## JDBC 数据库识别

参考源码使用 `io.github.lbkones.pure.jdbc.SqlType.resolve(url)`，通过结果的 `dbType()`、`driverClassName()` 和 `validationQuery()` 读取识别信息。该入口只依赖 JDK 和 `ej-pure`，实际连接仍需应用引入驱动。旧版应用先核对解析到的 `ej-pure` 是否有此入口，原包 `easy4j.infra.common.utils.SqlType` 与 `JdbcUrlUtil.identifyDriver` 保留兼容。

未知产品返回 `DbType.OTHER`，未识别的驱动和校验语句为 `null`。包装协议可单独识别外层驱动。MySQL、PostgreSQL 兼容产品需在取得连接后由 `ej-db-access` 确认，支持识别驱动不代表已提供该产品的 ORM 或建表方言。

## 订单分组和索引

示例中先滤除空元素和不参与分组的数据。索引使用参考版本 `ListTs.toMap` 的重复键保留首项行为。业务校验用失败条件调用 `checkTrue`，参考版本中失败条件为真且消息键非空时抛出异常。示例消息键及参数见[中英文国际化](application.md#中英文国际化)。

```java
import easy4j.infra.common.exception.EasyException;
import easy4j.infra.common.header.CheckUtils;
import io.github.lbkones.pure.collection.ListTs;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 演示按查询结果生成订单分组和索引。
 */
final class OrderGroupingExample {
    /**
     * 按客户标识分组，组内保留查询顺序。
     *
     * @param orders 可为空的查询结果
     * @return 非空客户标识对应的订单组
     */
    static Map<Long, List<OrderRow>> groupByCustomer(Collection<OrderRow> orders) {
        return ListTs.groupBy(
                ListTs.filter(orders, order -> order != null && order.customerId() != null),
                OrderRow::customerId
        );
    }

    /**
     * 按订单标识建立索引，重复标识保留首项。
     *
     * @param orders 可为空的查询结果
     * @return 订单索引，跳过空标识
     */
    static Map<Long, OrderRow> indexById(Collection<OrderRow> orders) {
        return ListTs.toMap(ListTs.filter(orders, Objects::nonNull), OrderRow::id);
    }

    /**
     * 校验请求数量。
     *
     * @param requested 请求数量，须大于零
     * @throws EasyException 数量小于等于零时抛出
     */
    static void validateQuantity(int requested) {
        CheckUtils.checkTrue(requested <= 0, "ORDER_QUANTITY_INVALID", String.valueOf(requested));
    }

    /**
     * 仅在分组和索引过程中使用的临时值，不作数据库实体或接口返回对象。
     *
     * @param id 订单标识
     * @param customerId 客户标识，可为空
     */
    record OrderRow(Long id, Long customerId) {
    }
}
```

## MapStruct 无法处理的动态拷贝

源类型和目标类型在编译期已知时，按[对象映射](application.md#对象映射)使用 `@Mapper(uses = {TransferMapper.class})` 复用预置转换，更新已有对象时使用 `@MappingTarget` 和空值策略。字段异名、需要自定义转换、未生成实现类时，先检查映射声明、转换方法或注解处理器。

当运行时加载的扩展决定源和目标类型，MapStruct 无法预先生成映射时，可使用下面的 `BeanUtil` 示例。调用方应先校验可写字段白名单。示例跳过源空值，允许覆盖同名字段，保留标识和版本。显式清空字段沿用应用的更新协议。

参考源码支持与 getter 成对、返回 Bean 类型的链式 setter。对于 `isPrimary()` 这样的布尔 getter，映射键可用 `primary` 或 `isPrimary`。使用这些行为前，按应用实际解析的版本核对。

`toBean`、`mapToBean` 和 `copyToList` 可映射到 Record。框架按组件名匹配来源，支持下划线转驼峰及配置启用的大小写匹配，显式组件名优先。缺失、排除或跳过的组件使用 Java 默认值，最终由规范构造器执行校验。

`skipErrors` 可跳过读取、转换或写入失败的属性，构造器校验失败仍会抛出。严格模式向已有 Bean 拷贝时，抛出异常前已写入的属性会保留。Bean 子类已明确指定父类泛型实参时，字段和 setter 使用对应的具体类型转换。

```java
import io.github.lbkones.pure.bean.BeanUtil;

import java.util.Set;

/**
 * 对运行时才能确定类型的扩展对象执行同名属性的局部更新。
 */
final class OrderPatchExample {
    /**
     * 拷贝非空属性，保留目标标识及版本。
     *
     * @param patch 已由调用方校验字段范围的动态来源对象
     * @param target 待更新的订单实体
     */
    static void apply(Object patch, Object target) {
        BeanUtil.copyProperties(
                patch,
                target,
                new BeanUtil.CopyOptions(true, true, Set.of("id", "version"))
        );
    }
}
```
