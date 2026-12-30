# 常用工具

相对包名以 `io.github.lbkones.pure` 开头。按实际版本核对签名和同名类的完整包名。

| 场景 | 优先查找 | 核对项 |
| --- | --- | --- |
| 集合分组、筛选、索引 | `collection.ListTs`、`ListTs.toMap` | 空元素、空键、重复键、遍历顺序和副本语义 |
| Guava 风格集合操作 | `collection.Lists`、`Maps`、`Sets` | 实时视图、只读快照、返回类型 |
| 字符串与分隔符 | `text.StrUtil`、`SP` | 字面拆分、正则拆分、空值及空字段 |
| 类之间的拷贝 | [MapStruct 映射](application.md#对象映射)，仅在无法实现时用 `bean.BeanUtil` | 字段白名单、空值覆盖、注解处理器生成结果 |
| 类型转换和反射 | `bean.Convert`、`bean.ReflectUtil` | 目标类型、转换失败策略、成员可见性 |
| 日期、时间与耗时 | `time.DateUtil`、`LocalDateTimeUtil`、`SystemClock` | 时区和精度，时间戳使用墙钟，耗时使用单调时钟 |
| 通用断言与业务校验 | `core.Assert`、`io.github.lbkones.common.header.CheckUtils` | 条件触发方向、异常类型及业务错误码 |
| Spring 容器 | `spring.SpringUtil` | 应用 Bean 优先构造器注入，静态查找前确认容器已绑定 |
| 线程、执行器和停机钩子 | `concurrent.Easy4jThreads` | 生命周期、线程属性、队列、拒绝策略及关闭 |
| 树构建与查询 | `tree.TreeUtil` | 根标识、排序、孤立节点和重复标识 |
| 连接简写 | `net.ConnectionString` | `parse` 后使用 `url()`、`username()`、`password()`，`withDefaults` 仅补齐缺失凭据 |
| JDBC 产品、驱动与校验语句 | `jdbc.SqlType.resolve` | 直接传原始 JDBC 地址，保留包装协议或同一产品的专用驱动 |
| HTTP、流和 JDBC | `net.HttpUtil`、`io.IoUtil`、`jdbc.JdbcResultUtil` | 超时、编码、游标位置及资源关闭 |
| 加解密 | `crypto.SecureUtil`、`DigestUtil`、`KeyUtil` | 应用已有算法和协议、密钥来源、可选 Provider |

`concurrent.NamedThreadFactory` 构造时读取 `Easy4jThreads` 的 `-Deasy4j.virtual-threads.enable=true`。启用且 JVM 支持时创建命名虚拟线程，否则按线程组和守护属性创建平台线程。固定平台线程用 `NamedThreadFactory.platform(prefix, group, daemon, handler)`。

## 迁移已有工具调用

以下入口以 Easy4j 3.0.5 为准，使用前核对应用实际加载的 `ej-pure` 版本。

- `StrUtil.equalsAny(value, "0", "1")` 按内容区分大小写。两个空引用相等，候选数组为空时返回 false。
- `StrUtil.isBlankText`、`hasNonBlankText`、`isAllBlank`、`blankTextToDefault` 沿用文本映射规则，识别不间断空格和历史不可见占位字符。`isBlankText(Object)` 保留数字等非文本值。`hasBlankText` 检查成组必填项，未传参数或任一项为空白均返回 true。原有 `isBlank` 仍按 Java 空白字符判断。
- `StrUtil.trimBlank` 保留 null 输入，将全空白文本转为空串。`trimBlankToNull` 将两者都转为 null。
- `BeanUtil.CopyOptions.IGNORE_NULL_VALUES` 用于运行期局部更新，只覆盖非 null 属性，空字符串仍会写入。需要排除字段时应另行指定排除规则。
- `HttpUtil.createPost(url).form("name", value).form("type", type).execute()` 按字段首次插入顺序发送，传入未编码的值。重复设置同名字段时采用最后一次的值。

## JDBC 数据库识别

`io.github.lbkones.pure.jdbc.SqlType.resolve(url)` 只需 JDK 和 `ej-pure`，建连接另需驱动。用 `dbType()`、`driverClassName()`、`validationQuery()` 取结果。数据库枚举从 `io.github.lbkones.pure.jdbc.DbType` 导入。

未知产品返回 `DbType.OTHER`，未知驱动或校验语句返回 `null`。包装协议可单独识别外层驱动。MySQL、PostgreSQL 兼容产品由 `ej-db-access` 在连接后确认，ORM 和建表方言需另查支持范围。

## 订单分组和索引

先过滤空元素和无关数据。`ListTs.toMap` 遇重复键保留首项。`checkTrue` 在失败条件为真且消息键非空时抛异常，参数见[中英文国际化](application.md#中英文国际化)。

```java
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.header.CheckUtils;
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

编译期已知类型按[对象映射](application.md#对象映射)用 `@Mapper(uses = {TransferMapper.class})`。更新用 `@MappingTarget` 和空值策略。异名字段、自定义转换或缺少实现类时先查映射、转换方法和注解处理器。

仅在运行时才确定类型、MapStruct 无法生成映射时用 `BeanUtil`。先校验可写字段白名单。下例跳过空值、覆盖同名字段，保留标识和版本。显式清空按应用协议处理。

核对实际版本是否支持与 getter 成对且返回 Bean 的链式 setter。布尔 getter `isPrimary()` 可用 `primary` 或 `isPrimary` 映射。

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
