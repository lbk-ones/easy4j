/**
 * Copyright (c) 2025, libokun(2100370548@qq.com). All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.lbkones.ltltx.component;

import io.github.lbkones.base.properties.LtlProperties;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.dialect.DialectFactory;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.OrmFactory;
import io.github.lbkones.dbaccess.orm.conditions.IWhere;
import io.github.lbkones.dbaccess.orm.conditions.UpdateBuild;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import io.github.lbkones.ltltx.LocalMessage;
import io.github.lbkones.pure.core.Assert;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.SystemClock;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.jdbc.datasource.TransactionAwareDataSourceProxy;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.LongSupplier;

import static io.github.lbkones.ltltx.LocalMessage.*;

/**
 * 提供事务内发件和消息查询、重投及清理入口。
 * 两个 ORM 实例共享同一数据源。发件使用业务事务，投递状态变更使用短暂的自动提交操作。
 */
public class LtlTransactionService implements InitializingBean {
    private static final String DUE =
            "((status = 0 and next_attempt_at <= ?) or (status = 2 and lease_until <= ?))";
    private static final String ATTEMPTS_AVAILABLE = "delivery_attempts <= max_retries";

    private final DataSource dataSource;
    private final IDBAccess transactional;
    private final IDBAccess store;
    private final LtlProperties properties;
    private final boolean initializeSchema;
    private final LongSupplier clock;
    private String candidateSql;

    /**
     * 创建本地消息服务，程序化启动时同样遵守全局禁用自动建表的配置。
     *
     * @param source 与业务事务管理器共同使用的非空数据源
     * @param properties 已绑定的本地消息配置
     * @param initializeSchema 是否允许创建表和索引
     */
    public LtlTransactionService(DataSource source, LtlProperties properties, boolean initializeSchema) {
        this(source, properties, initializeSchema && !Easy4j.isDbAutoDdlDisabled(null), SystemClock::now);
    }

    /**
     * 使用指定时钟创建服务，便于验证租期和退避边界。
     *
     * @param source 与业务事务管理器共同使用的非空数据源
     * @param properties 已绑定的本地消息配置
     * @param initializeSchema 是否允许创建表和索引
     * @param clock 提供 Unix 毫秒时间戳的时钟
     */
    LtlTransactionService(DataSource source, LtlProperties properties, boolean initializeSchema, LongSupplier clock) {
        this.dataSource = source instanceof TransactionAwareDataSourceProxy proxy ? proxy.getTargetDataSource() : source;
        /*
         * 事务感知代理始终从事务管理器绑定的数据源取得物理连接，包括应用使用路由数据源的场景。
         * 自动提交的状态变更直接经 ORM 使用独立连接。
         */
        DataSource transactionSource = new TransactionAwareDataSourceProxy(dataSource);
        this.transactional = OrmFactory.getInternal(transactionSource,
                config -> config.setInTransaction(true).setPrintSqlIs(false));
        this.store = OrmFactory.getInternal(dataSource,
                config -> config.setInTransaction(false).setPrintSqlIs(false));
        this.properties = properties;
        this.initializeSchema = initializeSchema;
        this.clock = clock;
    }

    /**
     * 在首次接受发布前校验配置与目标表，必要时创建结构。
     *
     * @throws SQLException 无法读取数据库结构
     */
    @Override
    public void afterPropertiesSet() throws SQLException {
        validateRetries(properties.getMaxRetries());
        CheckUtils.checkTrue(properties.getBatchSize() < 1, "easy4j.ltl.batch-size must be positive");
        CheckUtils.checkTrue(properties.getLeaseDuration().toMillis() < 1
                        || properties.getPollInterval().toMillis() < 1 || properties.getRetryDelay().toMillis() < 1
                        || properties.getMaxRetryDelay().compareTo(properties.getRetryDelay()) < 0,
                "easy4j.ltl durations must be at least 1ms and max-retry-delay must cover retry-delay");
        LocalMessageSchema.initialize(dataSource, store, initializeSchema);
        /*
         * 周期轮询只需要有界的候选列表。复用方言分页 SQL，省去 ORM 完整分页的总条数查询。
         */
        try (var connection = store.getConnection()) {
            candidateSql = DialectFactory.get(connection).getPageSql(
                    "select msg_id, created_at from sys_local_message where " + DUE + " order by created_at, msg_id",
                    new Page<>(1, properties.getBatchSize()));
        }
    }

    /**
     * 在当前业务事务内保存一条待投递消息，使用模块配置中的重试次数。
     *
     * @param topic 消费者注册的主题，最多 255 个字符
     * @param businessKey 可选的业务关联键，最多 255 个字符
     * @param payload 可序列化为 JSON 的消息内容，可为空
     * @return 可用于查询和消费幂等的消息 ID
     * @throws IllegalStateException 当前线程没有使用同一数据源的事务
     */
    public String publish(String topic, String businessKey, Object payload) {
        return publish(topic, businessKey, payload, properties.getMaxRetries());
    }

    /**
     * 使用消息独立的重试预算在业务事务中发件。
     *
     * @param topic 消费者注册的主题，最多 255 个字符
     * @param businessKey 可选的业务关联键，最多 255 个字符
     * @param payload 可序列化为 JSON 的消息内容，可为空
     * @param maxRetries 首次投递之外允许的重试次数，可为零
     * @return 可用于查询和消费幂等的消息 ID
     * @throws IllegalStateException 当前线程没有使用同一数据源的事务
     */
    public String publish(String topic, String businessKey, Object payload, int maxRetries) {
        checkTopic(topic);
        validateRetries(maxRetries);
        CheckUtils.checkTrue(businessKey != null && businessKey.length() > 255, "businessKey exceeds 255 characters");
        Object resource = TransactionSynchronizationManager.getResource(dataSource);
        Assert.state(TransactionSynchronizationManager.isActualTransactionActive()
                        && resource instanceof ConnectionHolder,
                "发布本地消息需要同一数据源上的活动事务");
        var holder = (ConnectionHolder) resource;
        try {
            Assert.state(!holder.getConnection().getAutoCommit(), "发布本地消息需要非自动提交的事务连接");
        } catch (SQLException failure) {
            throw new IllegalStateException("无法检查本地消息的事务连接", failure);
        }

        long now = clock.getAsLong();
        var message = new LocalMessage();
        message.setMsgId(UUID.randomUUID().toString());
        message.setTopic(topic);
        message.setBusinessKey(businessKey);
        message.setContent(payload == null ? "null" : JacksonUtil.toJsonContainNull(payload));
        message.setStatus(PENDING);
        message.setMaxRetries(maxRetries);
        message.setDeliveryAttempts(0);
        message.setNextAttemptAt(now);
        message.setCreatedAt(now);
        message.setUpdatedAt(now);
        transactional.save(message, LocalMessage.class);
        return message.getMsgId();
    }

    /**
     * 查询一条消息，当前事务中也可以读取自己的发件记录。
     *
     * @param id 非空消息 ID
     * @return 消息，不存在时为空
     */
    public LocalMessage findById(String id) {
        CheckUtils.checkTrue(StrUtil.isBlank(id), "id is required");
        return transactional.queryByPrimaryKey(id, LocalMessage.class);
    }

    /**
     * 查询死信，限制返回行数并按失败更新时间排序。
     *
     * @param limit 最大行数，必须大于零
     * @return 死信列表
     */
    public List<LocalMessage> findDead(int limit) {
        return firstPage(WhereBuild.get().eq("status", DEAD).asc("updated_at", "msg_id"), limit);
    }

    /**
     * 保留原消息 ID 重投一条死信，重置尝试次数并恢复原有重试预算。
     *
     * @param id 非空消息 ID
     * @return 是否有一条死信转回待投递
     */
    public boolean retryDead(String id) {
        CheckUtils.checkTrue(StrUtil.isBlank(id), "id is required");
        long now = clock.getAsLong();
        return store.update(new UpdateBuild()
                .setSql(true, """
                        status = 0, delivery_attempts = 0, next_attempt_at = ?, error_message = null,
                        lease_until = null, claim_token = null, updated_at = ?
                        """, now, now)
                .eq("msg_id", id).eq("status", DEAD), LocalMessage.class) == 1;
    }

    /**
     * 分批删除指定时间之前已投递成功的记录。每行删除时重新检查成功状态和时间条件。
     *
     * @param before 成功记录更新时间的排他上界
     * @param limit 一次最多删除的行数，必须大于零
     * @return 实际删除的行数
     */
    public int purgeSentBefore(Instant before, int limit) {
        CheckUtils.notNull(before, "before");
        /*
         * 数据库只保留毫秒，将排他时间上界转换为最近的可删除毫秒，保留纳秒精度的调用语义。
         */
        long bound = before.minusNanos(1).toEpochMilli();
        var rows = firstPage(WhereBuild.get().select("msg_id", "updated_at")
                .eq("status", SENT).lte("updated_at", bound).asc("updated_at", "msg_id"), limit);
        int deleted = 0;
        for (LocalMessage row : rows) {
            deleted += store.delete(WhereBuild.get().eq("msg_id", row.getMsgId())
                    .eq("status", SENT).lte("updated_at", bound), LocalMessage.class);
        }
        return deleted;
    }

    /**
     * 从数据库读取一轮候选 ID。开始投递前还需原子领取。
     *
     * @return 按创建顺序排列且有上限的候选 ID 列表
     */
    List<String> candidates() {
        long now = clock.getAsLong();
        return store.query(candidateSql, LocalMessage.class, now, now).stream()
                .map(LocalMessage::getMsgId).toList();
    }

    /**
     * 竞争一条到期消息并发放一次性租约令牌。用完尝试次数的过期租约转为死信。
     *
     * @param id 候选消息 ID
     * @param token 本次领取独占的非空令牌
     * @return 领取到的消息，领取失败时为空
     */
    LocalMessage claim(String id, String token) {
        long now = clock.getAsLong();
        int updated = store.update(new UpdateBuild()
                .setSql(true, """
                        status = 2, lease_until = ?, claim_token = ?, updated_at = ?,
                        delivery_attempts = delivery_attempts + 1
                        """, now + properties.getLeaseDuration().toMillis(), token, now)
                .eq("msg_id", id).sql(ATTEMPTS_AVAILABLE).sql(DUE, now, now), LocalMessage.class);
        if (updated == 1) {
            return store.queryOne("""
                    select * from sys_local_message where msg_id = ? and claim_token = ? and status = 2
                    """, LocalMessage.class, id, token);
        }
        store.update(new UpdateBuild()
                .setSql(true, """
                        status = 3, lease_until = null, claim_token = null, next_attempt_at = null,
                        error_message = ?, updated_at = ?
                        """, "投递租约到期且尝试次数已用完", now)
                .eq("msg_id", id).eq("status", PROCESSING).lte("lease_until", now)
                .sql("delivery_attempts > max_retries"), LocalMessage.class);
        return null;
    }

    /**
     * 仅持有当前租约的投递可确认结果。处理失败后按指数退避重新入队，或者保存为死信。
     *
     * @param id 消息 ID
     * @param token 领取时的令牌
     * @param attempts 本次领取后的累计尝试次数
     * @param retries 首次投递之外允许的重试次数
     * @param failure 处理异常，为空表示成功
     * @return 是否仍持有该消息并提交了回执
     */
    boolean complete(String id, String token, int attempts, int retries, Throwable failure) {
        long now = clock.getAsLong();
        var update = new UpdateBuild();
        if (failure == null) {
            update.setSql(true, "status = 1, next_attempt_at = null, error_message = null");
        } else {
            String error = StrUtil.subPre(failure.getClass().getSimpleName() + " " + failure.getMessage(), 1024);
            if (attempts <= retries) {
                update.setSql(true, "status = 0, next_attempt_at = ?, error_message = ?", now + retryDelay(attempts), error);
            } else {
                update.setSql(true, "status = 3, next_attempt_at = null, error_message = ?", error);
            }
        }
        return store.update(update
                .setSql(true, "updated_at = ?, lease_until = null, claim_token = null", now)
                .eq("msg_id", id).eq("status", PROCESSING).eq("claim_token", token), LocalMessage.class) == 1;
    }

    /**
     * 通过 ORM 的方言分页查询有界结果，避免一次性加载所有待处理记录。
     *
     * @param where 可包含排版和投影的固定查询条件
     * @param limit 最大行数，必须大于零
     * @return 当前条件下的第一页
     */
    private List<LocalMessage> firstPage(IWhere where, int limit) {
        CheckUtils.checkTrue(limit < 1, "limit must be positive");
        return store.queryPage(where, new Page<>(1, limit), LocalMessage.class).getRecords(LocalMessage.class);
    }

    /**
     * 计算随失败次数翻倍的退避时长，提前判断上限以避免乘法溢出。
     *
     * @param attempts 已经发生的尝试次数，从一开始
     * @return 下一次领取前等待的毫秒数
     */
    private long retryDelay(int attempts) {
        long delay = properties.getRetryDelay().toMillis();
        long cap = properties.getMaxRetryDelay().toMillis();
        for (int i = 1; i < attempts && delay < cap; i++) {
            delay = delay > cap / 2 ? cap : delay * 2;
        }
        return delay;
    }

    /**
     * 校验生产端和消费端约定的主题可存储。
     *
     * @param topic 消息主题
     */
    static void checkTopic(String topic) {
        CheckUtils.checkTrue(StrUtil.isBlank(topic) || topic.length() > 255, "topic must have 1 to 255 characters");
    }

    /**
     * 校验重试次数，使包含首发的总尝试次数可用有符号整数存储。
     *
     * @param retries 首发之外允许的次数
     */
    private static void validateRetries(int retries) {
        CheckUtils.checkTrue(retries < 0 || retries == Integer.MAX_VALUE,
                "maxRetries must be in [0, 2147483646]");
    }

}
