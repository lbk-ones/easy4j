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
package easy4j.module.idempotent.rules;

import easy4j.infra.base.starter.env.Easy4j;
import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.text.StrUtil;
import easy4j.infra.context.api.idempotent.Easy4jIdempotentStorage;
import io.github.lbkones.pure.collection.ListTs;
import easy4j.infra.context.Easy4jContextFactory;
import easy4j.infra.context.api.lock.DbLock;
import easy4j.infra.dbaccess.OrmInternal;
import easy4j.infra.dbaccess.SqlFileEnums;
import easy4j.infra.dbaccess.orm.IDBAccess;
import easy4j.module.idempotent.rules.datajdbc.Easy4jKeyIdempotent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;

import java.time.Duration;
import java.util.Date;
import java.util.Iterator;
import java.util.List;

/**
 * 使用主库记录幂等键和有效期。清理缓存归当前应用持有，定时任务由 Spring 管理。
 * 禁用自动建表时仅提供显式加锁和释放能力，过期记录由应用自行清理。
 */
@Component("dbIdempotentStorage")
@Slf4j
public class DbEasy4jIdempotentStorage implements Easy4jIdempotentStorage, InitializingBean, SchedulingConfigurer {

    public static final String DB_EASY4J_IDEMPOTENT_KEY = "db-easy4j-idempotent-key";

    private IDBAccess dbAccess;
    @Autowired
    private Environment environment;
    private boolean cleanupEnabled;
    private final List<Easy4jKeyIdempotent> cache = ListTs.newCopyOnWriteArrayList();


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
            if (!cache.isEmpty()) {
                Iterator<Easy4jKeyIdempotent> iterator = cache.iterator();
                while (iterator.hasNext()) {
                    Easy4jKeyIdempotent keyIdempotent = iterator.next();
                    if (keyIdempotent.getExpireDate().getTime() < System.currentTimeMillis()) {
                        try {
                            dbAccess.deleteById(keyIdempotent, Easy4jKeyIdempotent.class);
                            iterator.remove();
                        } catch (Exception e) {
                            log.error(LogUtil.compact("幂等表删除失败"), e);
                        }
                    }
                }
            } else {
                List<Easy4jKeyIdempotent> all = dbAccess.queryAll(Easy4jKeyIdempotent.class);
                for (Easy4jKeyIdempotent keyIdempotent : all) {
                    if (keyIdempotent.getExpireDate().getTime() < System.currentTimeMillis()) {
                        try {
                            dbAccess.deleteById(keyIdempotent, Easy4jKeyIdempotent.class);
                        } catch (Exception e) {
                            log.error(LogUtil.compact("幂等表删除失败"), e);
                        }
                    }
                }
            }
        } finally {
            dbLock.unLock(DB_EASY4J_IDEMPOTENT_KEY);
        }

    }

    /**
     * 向幂等表插入请求键，成功时标记当前请求。没有清理任务时不累积待清理对象。
     *
     * @param key 请求键，空白时直接放行
     * @param expireSeconds 有效期，单位为秒
     * @param request 成功加锁后写入标记的请求
     * @return 已有同名键时返回假，否则返回真
     */
    @Override
    public boolean acquireLock(String key, int expireSeconds, HttpServletRequest request) {

        try {
            if (StrUtil.isBlank(key)) {
                return true;
            }
            Easy4jKeyIdempotent easy4jKeyIdempotent = new Easy4jKeyIdempotent();
            easy4jKeyIdempotent.setIdeKey(key);
            Date date = new Date();
            long time = date.getTime() + (expireSeconds * 1000L);
            Date da = new Date(time);
            easy4jKeyIdempotent.setExpireDate(da);
            database().save(easy4jKeyIdempotent, Easy4jKeyIdempotent.class);
            if (cleanupEnabled) {
                cache.add(easy4jKeyIdempotent);
            }
            request.setAttribute(IS_LOCK, "1");
        } catch (DuplicateKeyException e) {
            return false;
        }
        return true;
    }

    /**
     * 主动释放幂等键，并移除对应的本地清理记录。
     *
     * @param key 需要释放的业务键，空值时直接返回
     */
    @Override
    public void releaseLock(String key) {
        if (StrUtil.isEmpty(key)) return;
        Easy4jKeyIdempotent easy4jKeyIdempotent = new Easy4jKeyIdempotent();
        easy4jKeyIdempotent.setIdeKey(key);
        database().deleteById(easy4jKeyIdempotent, Easy4jKeyIdempotent.class);
        cache.removeIf(e -> e.getIdeKey().equals(key));
    }
}
