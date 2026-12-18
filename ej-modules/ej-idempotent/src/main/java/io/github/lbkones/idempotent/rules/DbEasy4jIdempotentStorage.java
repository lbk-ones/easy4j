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
package io.github.lbkones.idempotent.rules;

import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.context.Easy4jContextFactory;
import io.github.lbkones.context.api.idempotent.Easy4jIdempotentStorage;
import io.github.lbkones.context.api.lock.DbLock;
import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.dbaccess.SqlFileEnums;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.conditions.FUpdateBuild;
import io.github.lbkones.dbaccess.orm.conditions.FWhereBuild;
import io.github.lbkones.idempotent.rules.datajdbc.Easy4jKeyIdempotent;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.time.DateUtil;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Date;
import java.util.concurrent.TimeUnit;

/**
 * 使用主库记录幂等键和有效期，按请求保存对应的释放条件。过期清理由 Spring 定时调用。
 * 禁用自动建表时仅提供显式加锁和释放能力，过期记录由应用自行清理。
 */
@Component("dbIdempotentStorage")
@Slf4j
public class DbEasy4jIdempotentStorage implements Easy4jIdempotentStorage, InitializingBean, SchedulingConfigurer {

    public static final String DB_EASY4J_IDEMPOTENT_KEY = "db-easy4j-idempotent-key";

    private static final String LEASE_ATTRIBUTE = DbEasy4jIdempotentStorage.class.getName() + ".lease";

    private IDBAccess dbAccess;
    @Autowired
    private Environment environment;
    private boolean cleanupEnabled;

    /**
     * 在存储可用前同步创建幂等记录表，复用迁移前已经完成的初始化结果。
     * 全局禁用时不获取主库连接，应用仍可主动使用预先部署的表。
     *
     * @throws IllegalStateException 初始化幂等记录表失败
     */
    @Override
    public void afterPropertiesSet() throws Exception {
        cleanupEnabled = !Easy4j.isDbAutoDdlDisabled(environment);
        if (cleanupEnabled) {
            OrmInternal.initDb(SqlFileEnums.DB_IDEMPOTENT);
            dbAccess = OrmInternal.getNoTransactionOrm();
        }
    }

    /**
     * 未预先初始化时，首次幂等请求使用框架缓存的主库访问对象。
     *
     * @return 主库非事务 ORM
     */
    private IDBAccess database() {
        return dbAccess == null ? OrmInternal.getNoTransactionOrm() : dbAccess;
    }

    /**
     * 沿用原有五分钟固定频率，禁用时不注册任务，避免每轮访问锁表和幂等表。
     *
     * @param registrar 所属应用的 Spring 任务登记器
     */
    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (cleanupEnabled) {
            registrar.addFixedRateTask(this::scheduleIdempotentDb, Duration.ofMinutes(5));
        }
    }

    /**
     * 持有分布式锁期间清理过期幂等记录，未启用清理或未获得锁时直接返回。
     */
    public void scheduleIdempotentDb() {
        if (!cleanupEnabled) return;
        DbLock dbLock = Easy4jContextFactory.sysLock();
        try {
            dbLock.lock(DB_EASY4J_IDEMPOTENT_KEY, 5, "web-idempotent-db-clear-lock");
        } catch (Exception e) {
            return;
        }
        try {
            /*
             * 每个节点都可能接管同一个过期键。由数据库在删除时判断有效期，
             * 避免依赖本节点缓存，也不会按旧快照误删其他节点已经续用的记录。
             */
            var expired = FWhereBuild.get(Easy4jKeyIdempotent.class)
                    .lte(Easy4jKeyIdempotent::getExpireDate, new Date());
            dbAccess.delete(expired, Easy4jKeyIdempotent.class);
        } catch (RuntimeException failure) {
            log.error("清理过期幂等记录失败", failure);
        } finally {
            dbLock.unLock(DB_EASY4J_IDEMPOTENT_KEY);
        }

    }

    /**
     * 新请求优先插入幂等键，遇到过期键时原子接管，无需等待定时清理。
     *
     * @param key 请求键，空白时直接放行
     * @param expireSeconds 有效期，单位为秒，非正值立即过期
     * @param request 成功加锁后写入标记的请求
     * @return 同名有效键已被占用时返回假，成功获取或空白键返回真
     */
    @Override
    public boolean acquireLock(String key, int expireSeconds, HttpServletRequest request) {

        if (StrUtil.isBlank(key)) {
            return true;
        }
        Date now = new Date();
        Date expires = DateUtil.offsetSecond(now, expireSeconds);
        /*
         * 旧版 MySQL 的 TIMESTAMP 和 SQL Server 的 DATETIME 不能完整保留毫秒。
         * 统一对齐到整秒，正租期向上取整，避免提前放行或按原始毫秒值匹配不到记录。
         */
        switch (DbType.getDbType(Easy4j.getDbType())) {
            case MYSQL, MARIADB, SQL_SERVER, SQL_SERVER2005 -> {
                long seconds = TimeUnit.MILLISECONDS.toSeconds(expires.getTime());
                if (expireSeconds > 0 && TimeUnit.SECONDS.toMillis(seconds) < expires.getTime()) {
                    seconds++;
                }
                expires = new Date(TimeUnit.SECONDS.toMillis(seconds));
            }
            default -> {
                /*
                 * 其他内置建表脚本的时间字段支持毫秒，保留原始截止时间。
                 */
            }
        }
        var lease = new Easy4jKeyIdempotent();
        lease.setIdeKey(key);
        lease.setExpireDate(expires);
        IDBAccess access = database();
        try {
            access.save(lease, Easy4jKeyIdempotent.class);
        } catch (DuplicateKeyException conflict) {
            var expired = FUpdateBuild.get(Easy4jKeyIdempotent.class)
                    .set(true, Easy4jKeyIdempotent::getExpireDate, expires)
                    .eq(Easy4jKeyIdempotent::getIdeKey, key)
                    .lte(Easy4jKeyIdempotent::getExpireDate, now);
            if (access.update(expired, Easy4jKeyIdempotent.class) != 1) {
                return false;
            }
        }
        request.setAttribute(LEASE_ATTRIBUTE, lease);
        request.setAttribute(IS_LOCK, "1");
        return true;
    }

    /**
     * 按请求获得的键和过期时间释放，忽略未持有、已过期或重复完成的请求。
     *
     * @param key 本次请求的业务键
     * @param request 保存获取结果的请求
     */
    @Override
    public void releaseLock(String key, HttpServletRequest request) {
        if (!(request.getAttribute(LEASE_ATTRIBUTE) instanceof Easy4jKeyIdempotent lease)
                || !lease.getIdeKey().equals(key)) {
            return;
        }
        request.removeAttribute(LEASE_ATTRIBUTE);
        if (!lease.getExpireDate().after(new Date())) {
            return;
        }
        /*
         * 请求在判断后也可能停顿。删除条件必须包含原有有效期，防止误删后来接管的键。
         */
        var owned = FWhereBuild.get(Easy4jKeyIdempotent.class)
                .eq(Easy4jKeyIdempotent::getIdeKey, key)
                .eq(Easy4jKeyIdempotent::getExpireDate, lease.getExpireDate());
        database().delete(owned, Easy4jKeyIdempotent.class);
    }

    /**
     * 兼容原有按键主动释放的入口，调用方应先确认仍持有该键。
     *
     * @param key 需要释放的业务键，空值时直接返回
     */
    @Override
    public void releaseLock(String key) {
        if (StrUtil.isEmpty(key)) return;
        Easy4jKeyIdempotent easy4jKeyIdempotent = new Easy4jKeyIdempotent();
        easy4jKeyIdempotent.setIdeKey(key);
        database().deleteById(easy4jKeyIdempotent, Easy4jKeyIdempotent.class);
    }
}
