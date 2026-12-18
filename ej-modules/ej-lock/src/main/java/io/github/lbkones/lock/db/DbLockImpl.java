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
package io.github.lbkones.lock.db;

import io.github.lbkones.pure.time.DateUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.spring.SpringUtil;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.context.AutoRegisterContext;
import io.github.lbkones.context.Easy4jContext;
import io.github.lbkones.context.api.lock.DbLock;
import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.dbaccess.domain.SysLock;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.orm.conditions.FUpdateBuild;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;

import java.util.Date;

/**
 * 通过应用主库维护跨节点的资源锁。锁实例持有所属应用的非事务 ORM，
 * 连接池由应用容器关闭。抢占仅通过主键和有效期在数据库内裁决，不在本地缓存所有权。
 */
@Slf4j
public class DbLockImpl implements DbLock, AutoRegisterContext {

    private final IDBAccess dbAccess = OrmInternal.getNoTransactionOrm();

    @Override
    public void lock(String key, Integer expire) {
        lock(key, expire, "none remark");
    }

    public void lock(String key, int minutes, String remark) {
        lockWith(key, minutes, remark);
    }

    /**
     * 插入新锁，或在主键冲突后一次性替换已经过期的记录。失败时不释放其他调用的锁。
     *
     * @param resourceId 资源标识，空白时跳过
     * @param minutes 有效期，单位分钟，负数时跳过，零表示立即过期
     * @param remark 本次加锁用途，空白时跳过
     * @throws EasyException 资源已被其他调用占用时返回 A00039
     */
    private void lockWith(String resourceId, int minutes, String remark) {
        if (StrUtil.isBlank(resourceId) || minutes < 0 || StrUtil.isBlank(remark)) {
            log.info("资源不符合加锁条件，资源标识 {}，有效期 {} 分钟", resourceId, minutes);
            return;
        }
        Date now = new Date();
        SysLock lease = new SysLock();
        lease.setId(resourceId);
        lease.setCreateDate(now);
        lease.setExpireDate(DateUtil.offsetMinute(now, minutes));
        lease.setRemark(remark);
        try {
            dbAccess.save(lease, SysLock.class);
        } catch (DuplicateKeyException conflict) {
            /*
             * 比较和替换必须在同一条 UPDATE 内完成。无过期时间的历史锁、其他线程
             * 刚接管的锁都不匹配。仅在失败后读取备注，记录可能已由原持有者主动释放。
             */
            var expired = FUpdateBuild.get(SysLock.class)
                    .set(true, SysLock::getCreateDate, now)
                    .set(true, SysLock::getExpireDate, lease.getExpireDate())
                    .set(true, SysLock::getRemark, remark)
                    .eq(SysLock::getId, resourceId)
                    .lte(SysLock::getExpireDate, now);
            if (dbAccess.update(expired, SysLock.class) != 1) {
                SysLock owner = dbAccess.queryByPrimaryKey(resourceId, SysLock.class);
                String reason = owner == null || owner.getRemark() == null ? "" : owner.getRemark();
                throw EasyException.wrap(BusCode.A00039, resourceId, reason);
            }
        }
        log.debug("资源加锁成功，资源标识 {}，有效期 {} 分钟", resourceId, minutes);
    }

    public void unLock(String key) {
        if (StrUtil.isBlank(key)) {
            return;
        }
        SysLock sysLock = new SysLock();
        sysLock.setId(key);
        dbAccess.deleteById(sysLock, SysLock.class);
    }

    @Override
    public void registerToContext(Easy4jContext easy4jContext) {
        DbLock dbLock = SpringUtil.getBean(DbLock.class);
        easy4jContext.register(dbLock);
    }
}
