# 应用包结构和接口模板

[目录](#文件放在哪里) · [模型](#请求实体和返回模型) · [请求类](#新增修改和分页请求) · [增删改查](#增删改查接口) · [MapStruct](#对象映射) · [Service](#业务接口与实现) · [国际化](#中英文国际化) · [验证](#验证)

## 文件放在哪里

订单示例使用 Easy4j 3.0.0 ORM，以 [AppApplication 启动类](startup.md)所在包为根包。已有项目沿用相邻功能的包和类型。

```text
src/main/java/<应用根包>/
├── AppApplication.java
├── auth/                           登录态、过滤器和身份上下文
├── config/OrderOrmConfig.java       Spring 装配和 Mapper 扫描
├── controller/
│   ├── PurchaseOrderController.java
│   └── req/
│       ├── PurchaseOrderControllerReq.java
│       ├── PurchaseOrderUpdateControllerReq.java
│       └── PurchaseOrderPageControllerReq.java
├── domains/PurchaseOrder.java       表实体及列映射
├── dto/PurchaseOrderDto.java        业务输出和跨层传输对象
├── enums/                           业务状态与枚举
├── mapper/PurchaseOrderMapper.java  数据库操作和联表查询
├── mapstruct/MapperStruct.java      编译期对象映射
├── service/
│   ├── IPurchaseOrderService.java
│   └── impl/PurchaseOrderServiceImpl.java
├── feign/                           下游客户端
│   ├── req/                         下游请求和响应模型
│   └── fallback/                    下游调用降级
└── utils/                           模块内复用的辅助逻辑，复杂集成按用途分子包
```

- HTTP 入参、下游契约分别放 `controller.req`、`feign.req`。区分可写字段、实体字段和 DTO 公开字段。`service.impl` 管理业务、权限和事务，`mapper` 管理数据库条件。
- `src/main/resources` 中按项目需要使用 `db/migration/<方言>`、`i18n/`、`META-INF/services/`。Easy4j ORM Mapper 无需生成 XML。测试在 `src/test/java` 下镜像对应业务包。
- 准备 Java 17、Spring MVC、ej-idempotent、ej-log、Jakarta Validation、OpenAPI 3、Lombok、MapStruct、ej-mapstruct 和[数据库示例](database.md)的 `OrderOrmConfig`、`PurchaseOrder`、`PurchaseOrderMapper`。限流另需 Sentinel。

## 请求实体和返回模型

- `controller.req` 下的请求类以 `ControllerReq` 结尾，实体放 `domains`，返回模型放 `dto` 或已有 VO 包。三者及列表、分页、嵌套响应中的业务对象均独立成文件，使用顶层 `public class`。`record` 仅用于配置或内部临时值。
- 请求、实体、返回模型用 Lombok `@Getter`、`@Setter`，实体保留无参构造。其他类优先用 Lombok，保留只读约束和自定义校验、计算。
- 用 OpenAPI 3.0 `@Schema` 标注类和字段，说明业务含义、状态值、单位或范围。仅实体加数据库注解。

## 接口返回

HTTP 边界只包装一层 `io.github.lbkones.common.header.EasyResult<T>`。单条、列表、分页分别返回 `EasyResult<PurchaseOrderDto>`、`EasyResult<List<PurchaseOrderDto>>`、`EasyResult<PageRes>`。无数据用 `EasyResult<Void>` 和 `EasyResult.ok(null)`。

业务校验失败沿用应用异常和统一异常处理。直接返回业务失败时按[中英文国际化](#中英文国际化)解析消息。不要手拼响应 Map、复制框架的 `EasyResult` 源码或硬编码消息字段名。文件流及已有外部协议遵守原始响应契约。

## 新增修改和分页请求

新增只收客户编号，服务初始化状态。修改从路径取主键，禁止改客户。分页条件独立校验。字段标题用 `@Schema(title = ...)`，双语提示见[字段与校验提示](webmvc.md#字段与校验提示)。

```java
package com.example.orders.controller.req;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;

/**
 * 声明下单时允许提交的字段，主键和初始状态由服务端生成。
 */
@Getter
@Setter
@Schema(description = "新增订单请求")
public class PurchaseOrderControllerReq {
    @Positive
    @Schema(title = "已授权的客户编号", example = "7")
    private long customerId;
}
```

```java
package com.example.orders.controller.req;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.Setter;

/**
 * 只允许修改订单状态。实际业务按当前状态、操作者和业务规则校验目标状态。
 */
@Getter
@Setter
@Schema(description = "修改订单状态请求")
public class PurchaseOrderUpdateControllerReq {
    @NotBlank
    @Pattern(regexp = "PAID|CANCELLED")
    @Schema(title = "目标状态", allowableValues = {"PAID", "CANCELLED"})
    private String status;
}
```

```java
package com.example.orders.controller.req;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.Setter;

/**
 * 限定订单分页的客户范围和每页条数。
 */
@Getter
@Setter
@Schema(description = "订单分页请求")
public class PurchaseOrderPageControllerReq {
    @Positive
    @Schema(title = "已授权的客户编号", example = "7")
    private long customerId;

    @Positive
    @Schema(title = "页码，从 1 开始", example = "1")
    private int pageNo;

    @Positive
    @Max(100)
    @Schema(title = "每页条数，范围为 1 至 100", example = "20")
    private int pageSize;
}
```

## 增删改查接口

新增、删除、修改都在方法上同时标注 `@WebIdempotent` 和 `@RequestLog`。查询包括按主键读取和联表分页。客户端使用 JSON，写请求携带有效的 `X-Access-Token`。

使用 Sentinel 时加载 [Sentinel 切面](startup.md#可选启动注解)，每个接口的 `@SentinelResource` 值、方法名和 OpenAPI `operationId` 同名，排除路径变量值。改名时同步流控规则。未启用时省略注解和导入。

```java
package com.example.orders.controller;

import com.alibaba.csp.sentinel.annotation.SentinelResource;
import com.example.orders.controller.req.PurchaseOrderControllerReq;
import com.example.orders.controller.req.PurchaseOrderPageControllerReq;
import com.example.orders.controller.req.PurchaseOrderUpdateControllerReq;
import com.example.orders.dto.PurchaseOrderDto;
import com.example.orders.service.IPurchaseOrderService;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.dbaccess.domain.PageRes;
import io.github.lbkones.log.RequestLog;
import io.github.lbkones.idempotent.WebIdempotent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 接收订单请求，校验入参并封装响应。业务层负责授权、事务和实体转换。
 */
@RestController
@Tag(name = "订单管理")
@RequestMapping(value = "/orders", produces = MediaType.APPLICATION_JSON_VALUE)
public class PurchaseOrderController {
    private final IPurchaseOrderService service;

    /**
     * 注入订单服务。
     *
     * @param service 由容器管理的订单业务实现
     */
    public PurchaseOrderController(IPurchaseOrderService service) {
        this.service = service;
    }

    /**
     * 新增订单，返回包含数据库生成主键的记录。
     *
     * @param request 通过校验的新增参数
     * @return 包含订单编号和初始状态的统一响应
     */
    @Operation(summary = "新增订单", operationId = "createOrder")
    @SentinelResource(value = "createOrder")
    @WebIdempotent
    @RequestLog
    @PostMapping
    public EasyResult<PurchaseOrderDto> createOrder(@Valid @RequestBody PurchaseOrderControllerReq request) {
        return EasyResult.ok(service.create(request));
    }

    /**
     * 按主键删除订单，找不到记录时交给统一异常处理。
     *
     * @param id 已授权的订单主键
     * @return 成功时无业务数据
     */
    @Operation(summary = "删除订单", operationId = "deleteOrder")
    @SentinelResource(value = "deleteOrder")
    @WebIdempotent
    @RequestLog
    @DeleteMapping("/{id}")
    public EasyResult<Void> deleteOrder(@PathVariable("id") long id) {
        service.deleteOrder(id);
        return EasyResult.ok(null);
    }

    /**
     * 修改路径指定订单的状态。
     *
     * @param id 已授权的订单主键
     * @param request 通过校验的目标状态
     * @return 成功时无业务数据
     */
    @Operation(summary = "修改订单状态", operationId = "changeOrderStatus")
    @SentinelResource(value = "changeOrderStatus")
    @WebIdempotent
    @RequestLog
    @PutMapping("/{id}/status")
    public EasyResult<Void> changeOrderStatus(
            @PathVariable("id") long id,
            @Valid @RequestBody PurchaseOrderUpdateControllerReq request) {
        service.changeStatus(id, request);
        return EasyResult.ok(null);
    }

    /**
     * 按主键返回单条订单。
     *
     * @param id 已授权的订单主键
     * @return 仅含可公开字段的订单
     */
    @Operation(summary = "查询订单详情", operationId = "getOrderDetail")
    @SentinelResource(value = "getOrderDetail")
    @GetMapping("/{id}")
    public EasyResult<PurchaseOrderDto> getOrderDetail(@PathVariable("id") long id) {
        return EasyResult.ok(service.detail(id));
    }

    /**
     * 查询启用客户的订单页，空页同样返回分页信息。
     *
     * @param request 已通过参数校验的分页条件
     * @return 包含订单 DTO 的分页结果
     */
    @Operation(summary = "分页查询启用客户的订单", operationId = "pageOrders")
    @SentinelResource(value = "pageOrders")
    @PostMapping("/page")
    public EasyResult<PageRes> pageOrders(@Valid @RequestBody PurchaseOrderPageControllerReq request) {
        return EasyResult.ok(service.pageOrders(request));
    }
}
```

- `ej-idempotent` 的 MVC 拦截器默认使用 token 生成键，按配置选择 Redis 或数据库存储。免登录或没有可用键时可能跳过。锁在请求结束后释放，防并发重复提交。需要跨请求防重时还应持久化业务唯一键并建立唯一约束。
- `ej-log` 的 `@RequestLog` 默认请求写库，检查 `easy4j.db-request-log-enable` 和路径规则。只输出应用日志可用 `@RequestLog(writeToDb = false)`。
- [关闭自动建表](configuration.md#关闭自动建表和后台轮询)后，数据库幂等、请求日志（含仅打印模式）和操作日志都跳过。需要防并发重复提交时，使用已配置的 Redis 幂等存储。请求完成时拦截器调用 `Easy4jIdempotentStorage.releaseLock(key, request)`，已有实现默认转给单参数方法。Redis 使用请求凭据与 Lua 脚本校验后删除，需允许脚本执行。业务代码不要在请求结束时自行按键删除锁。旧节点仍可能直接按键释放，混合部署时先让旧节点上的在途写请求完成。

## 对象映射

优先扩展现有 `MapperStruct`。引入 `ej-mapstruct`，将 `TransferMapper.class` 加入 `@Mapper(uses = {TransferMapper.class})` 的 `uses` 列表。核对字符串、数字、日期时间和空值处理，`Long` 转 `String` 复用 `longToString`。

下例通过 `MapperStruct.instance` 获取转换器。若应用采用 Spring 注入，保留 `@Mapper(componentModel = "spring", uses = {TransferMapper.class})` 并使用构造器注入。核对 `org.mapstruct:mapstruct` 和注解处理器 `org.mapstruct:mapstruct-processor` 的实际版本及生成目录。下面的映射示例使用 1.5.5.Final 验证。

```java
package com.example.orders.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

/**
 * 仅公开订单编号和状态。
 */
@Getter
@Setter
@Schema(name = "PurchaseOrderDto", description = "订单分页记录")
public class PurchaseOrderDto {
    @Schema(description = "订单主键", example = "2")
    private Long id;

    @Schema(description = "订单状态码", example = "PAID")
    private String status;
}
```

```java
package com.example.orders.mapstruct;

import com.example.orders.controller.req.PurchaseOrderControllerReq;
import com.example.orders.domains.PurchaseOrder;
import com.example.orders.dto.PurchaseOrderDto;
import io.github.lbkones.mapstruct.TransferMapper;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.factory.Mappers;
import java.util.List;

/**
 * 将持久化实体转换为对外 DTO，统一列表与单条记录的字段规则。
 */
@Mapper(uses = {TransferMapper.class})
public interface MapperStruct {
    MapperStruct instance = Mappers.getMapper(MapperStruct.class);

    /**
     * 根据创建请求生成订单，主键由数据库分配。
     *
     * @param request 不为空的创建请求
     * @return 仅包含客户编号和初始状态的订单
     */
    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "customerId", source = "customerId")
    @Mapping(target = "orderStatus", constant = "NEW")
    PurchaseOrder toEntity(PurchaseOrderControllerReq request);

    /**
     * 将实体状态映射为接口约定的字段名。
     *
     * @param order 订单实体，可为空
     * @return 订单 DTO，输入为空时返回空
     */
    @Mapping(target = "status", source = "orderStatus")
    PurchaseOrderDto toDto(PurchaseOrder order);

    /**
     * 逐项复用单条转换规则并保持原顺序。
     *
     * @param orders 订单列表，可为空
     * @return 转换后的列表，输入为 null 时返回 null
     */
    List<PurchaseOrderDto> toDtos(List<PurchaseOrder> orders);
}
```

更新已有对象使用 `@MappingTarget`。白名单写入可用 `@BeanMapping(ignoreByDefault = true)` 逐项声明允许修改的字段，保护主键、租户、版本和审计字段。仅在空值表示不修改时使用 `NullValuePropertyMappingStrategy.IGNORE`。复杂转换先检查项目的 `uses`、转换方法和 `@AfterMapping`。只有 MapStruct 无法实现时才使用 [BeanUtil 动态拷贝](utilities.md#mapstruct-无法处理的动态拷贝)。

## 业务接口与实现

业务接口绑定实体，业务方法返回 DTO。基类与旧版兼容见[通用业务服务](database.md#通用业务服务)。示例为单主键订单，假设已验证客户及订单权限。接入时所有读写均须限制权限范围，包括主键操作。

```java
package com.example.orders.service;

import com.example.orders.controller.req.PurchaseOrderControllerReq;
import com.example.orders.controller.req.PurchaseOrderPageControllerReq;
import com.example.orders.controller.req.PurchaseOrderUpdateControllerReq;
import com.example.orders.domains.PurchaseOrder;
import com.example.orders.dto.PurchaseOrderDto;
import io.github.lbkones.dbaccess.domain.PageRes;
import io.github.lbkones.dbaccess.orm.base.IService;

/**
 * 提供订单业务操作，通用持久化方法仅供内部复用。
 */
public interface IPurchaseOrderService extends IService<PurchaseOrder> {
    /**
     * 创建初始状态为 NEW 的订单。
     *
     * @param request 已授权的下单参数
     * @return 新订单的可公开字段
     */
    PurchaseOrderDto create(PurchaseOrderControllerReq request);

    /**
     * 删除已授权的订单。
     *
     * @param id 订单主键
     * @throws io.github.lbkones.common.exception.EasyException 找不到订单
     */
    void deleteOrder(long id);

    /**
     * 仅允许从 NEW 变更状态。
     *
     * @param id 订单主键
     * @param request 已校验的目标状态
     * @throws io.github.lbkones.common.exception.EasyException 订单不存在或状态已变化
     */
    void changeStatus(long id, PurchaseOrderUpdateControllerReq request);

    /**
     * 查询订单详情。
     *
     * @param id 订单主键
     * @return 订单的可公开字段
     * @throws io.github.lbkones.common.exception.EasyException 找不到订单
     */
    PurchaseOrderDto detail(long id);

    /**
     * 查询启用客户的订单页。
     *
     * @param request 已校验的客户和分页参数
     * @return 包含订单 DTO 的分页结果
     */
    PageRes pageOrders(PurchaseOrderPageControllerReq request);
}
```

```java
package com.example.orders.service.impl;

import com.example.orders.controller.req.PurchaseOrderControllerReq;
import com.example.orders.controller.req.PurchaseOrderPageControllerReq;
import com.example.orders.controller.req.PurchaseOrderUpdateControllerReq;
import com.example.orders.domains.PurchaseOrder;
import com.example.orders.dto.PurchaseOrderDto;
import com.example.orders.mapper.PurchaseOrderMapper;
import com.example.orders.mapstruct.MapperStruct;
import com.example.orders.service.IPurchaseOrderService;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.domain.PageRes;
import io.github.lbkones.dbaccess.orm.base.ServiceImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 用通用服务完成单表操作，通过同一 Mapper 的业务方法查询启用客户的订单。
 * 写操作由 Spring 事务代理管理，不保存请求或查询构造器。
 */
@Service
public class PurchaseOrderServiceImpl
        extends ServiceImpl<PurchaseOrderMapper, PurchaseOrder>
        implements IPurchaseOrderService {

    /**
     * 将具体 Mapper 交给父类，避免重复注入。
     *
     * @param mapper 扫描注册的订单 Mapper
     */
    public PurchaseOrderServiceImpl(PurchaseOrderMapper mapper) {
        super(mapper);
    }

    /**
     * 只写入白名单字段，回填主键后转换为返回对象。
     *
     * @param request 已授权的下单参数
     * @return 新订单的编号和状态
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public PurchaseOrderDto create(PurchaseOrderControllerReq request) {
        PurchaseOrder order = MapperStruct.instance.toEntity(request);
        return MapperStruct.instance.toDto(save(order));
    }

    /**
     * 检查实际删除条数，避免将不存在的订单报告为成功。
     *
     * @param id 已授权的订单主键
     * @throws io.github.lbkones.common.exception.EasyException 找不到订单
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteOrder(long id) {
        CheckUtils.checkTrue(removeById(id) != 1, "ORDER_NOT_FOUND", String.valueOf(id));
    }

    /**
     * 将主键和原状态放入同一条更新语句，防止并发覆盖已完成的状态变更。
     *
     * @param id 已授权的订单主键
     * @param request 通过校验的目标状态
     * @throws io.github.lbkones.common.exception.EasyException 订单不存在或原状态已变化
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void changeStatus(long id, PurchaseOrderUpdateControllerReq request) {
        int changed = update(lambdaUpdate()
                .set(true, PurchaseOrder::getOrderStatus, request.getStatus())
                .eq(PurchaseOrder::getId, id)
                .eq(PurchaseOrder::getOrderStatus, "NEW"));
        CheckUtils.checkTrue(changed != 1, "ORDER_STATE_CONFLICT", String.valueOf(id));
    }

    /**
     * 读取单条记录并限制返回字段。
     *
     * @param id 已授权的订单主键
     * @return 订单编号和状态
     * @throws io.github.lbkones.common.exception.EasyException 找不到订单
     */
    @Override
    public PurchaseOrderDto detail(long id) {
        PurchaseOrder order = getById(id);
        CheckUtils.checkTrue(order == null, "ORDER_NOT_FOUND", String.valueOf(id));
        return MapperStruct.instance.toDto(order);
    }

    /**
     * 只替换本页记录，保留数据库计算的总数、页码和页大小。
     *
     * @param request 已校验的客户和分页参数
     * @return 当前页业务数据，无匹配记录时列表为空
     */
    @Override
    public PageRes pageOrders(PurchaseOrderPageControllerReq request) {
        PageRes result = baseMapper.activeOrderPage(
                request.getCustomerId(),
                new Page<>(request.getPageNo(), request.getPageSize())
        );
        return result.setRecords(MapperStruct.instance.toDtos(result.getRecords(PurchaseOrder.class)));
    }
}
```

## 中英文国际化

新应用默认支持 `zh_CN` 和 `en_US`。`ej-webmvc` 的 `EasyLocaleResolver` 依次查 `lang` 请求参数、同名请求头、`easy4j.default-i18n`（默认 `zh_CN`），忽略 JSON 字段。例 `POST /orders/page?lang=en_US`，也支持 `en-US`、`en`、`zh-CN`、`zh`。兼容和缺译见[全局异常处理与校验](webmvc.md)。

应用在 `src/main/resources/i18n/` 下使用 UTF-8 维护以下资源。若使用 `messages.properties` 作为基础资源，内容与中文版同步。框架的 `sys` 资源优先加载，业务键避免与系统码重名。

`messages_zh_CN.properties`

```properties
ORDER_NOT_FOUND=订单 {0} 不存在
ORDER_STATE_CONFLICT=订单 {0} 不存在或状态已变化
ORDER_QUANTITY_INVALID=订单数量必须大于零，当前值为 {0}
```

`messages_en_US.properties`

```properties
ORDER_NOT_FOUND=Order {0} was not found.
ORDER_STATE_CONFLICT=Order {0} was not found or its status has changed.
ORDER_QUANTITY_INVALID=Order quantity must be positive. Received {0}.
```

- 复用已有业务错误码，保持两份资源的键和占位参数一致。参见[订单数量校验](utilities.md#订单分组和索引)，`CheckUtils.checkTrue` 传入消息键和参数，由全局异常处理器调用 `EasyResult.toI18n`。需要直接返回失败时可用 `EasyResult.parseFromI18n("ORDER_QUANTITY_INVALID", String.valueOf(requested))`。
- `EasyResult.ok(data)` 使用框架的成功文案。自定义提示通过 `io.github.lbkones.common.i18n.I18nUtils.getMessage(key, args)` 解析。校验注解使用可本地化的默认消息或由目标应用校验器加载的资源键。错误码、字段名和状态码保持稳定。

## 验证

按以下顺序调用，路径里的 `{id}` 使用第一步响应的 `data.id`。

| 方法和路径 | JSON 请求体 | 验证 |
| --- | --- | --- |
| `POST /orders` | `{"customerId":7}` | 返回自增主键和 `NEW` |
| `GET /orders/{id}` | 无 | 只返回订单编号和状态 |
| `PUT /orders/{id}/status` | `{"status":"PAID"}` | 更新成功。再次变更返回 `ORDER_STATE_CONFLICT` |
| `POST /orders/page` | `{"customerId":7,"pageNo":1,"pageSize":20}` | 客户启用时分页记录包含修改后的订单 |
| `DELETE /orders/{id}` | 无 | 删除成功。再次查询返回 `ORDER_NOT_FOUND` |

在加载 Web 拦截器的环境中，验证同一幂等键的并发提交、请求完成后的释放和三类写接口的请求日志。关闭自动建表后，验证数据库幂等和日志跳过，Redis 仍能拒绝重复请求。使用 Sentinel 时逐项核对五个接口的资源名，在测试环境验证限流只作用于指定资源。

本仓 `EasyResult.ok` 通过 `I18nUtils` 读取成功消息。优先使用应用已有的 Web 测试上下文。单独组装 MockMvc 时，确认 Servlet 上下文已加载 `io.github.lbkones.common.i18n.Config` 提供的 `I18nBean` 和 `I18nUtils`，并为 MockMvc 配置应用使用的语言解析器和异常处理器。测试环境同时支持 XML 和 JSON 时，请求加上 `Accept: application/json`，确保异常响应也按 JSON 解析。

用目标模块实际构建命令确认 Lombok 生成访问器、MapStruct 生成并填充目标属性、Spring 能注入业务 Mapper。核对 OpenAPI 模型和字段说明。准备一个有多条订单的启用客户和一个有订单的停用客户。验证第二页记录和总数、停用客户空页、非法页码和错误响应。检查序列化结果只有一层 `EasyResult`，记录包含 `id` 和 `status`，未暴露 `customerId` 或实体原始字段 `orderStatus`。

覆盖默认语言、`zh_CN`、`en_US` 的成功与失败响应，核对错误码、参数替换和英文漏译回退。
