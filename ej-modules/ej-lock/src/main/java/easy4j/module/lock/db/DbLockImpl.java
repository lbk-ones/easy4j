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
package easy4j.module.lock.db;

import io.github.lbkones.pure.time.DateUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.spring.SpringUtil;
import easy4j.infra.common.exception.EasyException;
import easy4j.infra.common.utils.BusCode;
import easy4j.infra.context.AutoRegisterContext;
import easy4j.infra.context.Easy4jContext;
import easy4j.infra.context.api.lock.DbLock;
import easy4j.infra.dbaccess.OrmInternal;
import easy4j.infra.dbaccess.domain.SysLock;
import easy4j.infra.dbaccess.orm.IDBAccess;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;

import java.util.Date;

@Slf4j
public class DbLockImpl implements DbLock, AutoRegisterContext {

    private final static IDBAccess dbAccess = OrmInternal.getNoTransactionOrm();

    @Override
    public void lock(String key, Integer expire) {
        lock(key, expire, "none remark");
    }

    public void lock(String key, int minutes, String remark) {
        lockWith(key, minutes, remark);
    }

    private void lockWith(String resourceId, int minutes, String remark) {

        if (StrUtil.isBlank(resourceId) || minutes < 0 || StrUtil.isBlank(remark)) {
            log.info("The resource does not meet the locking conditions " + resourceId + ":" + minutes + ":" + remark);
            return;
        }
        SysLock easy4jSysLock = new SysLock();
        easy4jSysLock.setId(resourceId);
        Date date1 = new Date();
        easy4jSysLock.setCreateDate(date1);
        easy4jSysLock.setExpireDate(DateUtil.offsetMinute(date1, minutes));
        easy4jSysLock.setRemark(remark);
        try {
            dbAccess.save(easy4jSysLock, SysLock.class);
            log.debug("The resource has been locked successfully:" + resourceId + ":" + remark);
        } catch (DuplicateKeyException e) {
            SysLock sysLock = new SysLock();
            sysLock.setId(resourceId);
            SysLock sysLock1 = dbAccess.queryById(sysLock,SysLock.class);
            int i  = dbAccess.deleteById(sysLock, SysLock.class);
            Date expireDate = sysLock1.getExpireDate();
            // expireDate == null always lock
            if (expireDate != null && new Date().after(expireDate)) {
                log.error("Failed to lock the resource:" + resourceId + ":" + remark + ":" + "but the old lock is expired");
                unLock(resourceId);
                Date date = new Date();
                easy4jSysLock.setCreateDate(date);
                easy4jSysLock.setExpireDate(DateUtil.offsetMinute(date, 5));
                // lock again
                try {
                    dbAccess.save(easy4jSysLock, SysLock.class);
                    log.debug("The resource has been locked successfully:" + resourceId + ":" + remark);
                    return;
                } catch (Exception e1) {
                    log.error("Failed to lock the resource:" + resourceId + ":" + remark);
                    throw EasyException.wrap(BusCode.A00039, resourceId, sysLock1.getRemark());
                }
            }
            throw EasyException.wrap(BusCode.A00039, resourceId, sysLock1.getRemark());
        }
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
