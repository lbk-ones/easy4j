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
package io.github.lbkones.seed.leaf;


import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.dbaccess.OrmInternal;
import io.github.lbkones.dbaccess.SqlFileEnums;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.pure.collection.ListTs;
import jakarta.annotation.Resource;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.List;

/**
 * 读写主库的号段分配记录，启动时准备分布式主键所需表。
 *
 * @author bokun.li
 * @date 2025-05
 */
@Service
public class LeafAllocDaoImpl implements LeafAllocDao, InitializingBean {

    @Resource
    private Environment environment;
    private IDBAccess dbaccess;

    /**
     * 号段服务可能在迁移前启动。禁用自动建表时跳过两张表的初始化和内部 ORM 获取，
     * 等到应用主动使用已部署的号段表时再读取。
     *
     * @throws IllegalStateException 初始化主键表失败
     */
    @Override
    public void afterPropertiesSet() throws Exception {
        if (Easy4j.isDbAutoDdlDisabled(environment)) return;
        OrmInternal.initDb(SqlFileEnums.DB_LEAF);
        OrmInternal.initDb(SqlFileEnums.DB_SNOW_IP);
        dbaccess = OrmInternal.getNoTransactionOrm();
    }

    /**
     * 自动建表关闭时只在显式调用中获取框架缓存的主库 ORM。
     *
     * @return 由框架管理的主库访问对象
     */
    private IDBAccess database() {
        return dbaccess == null ? OrmInternal.getNoTransactionOrm() : dbaccess;
    }

    /**
     * 按业务键读取当前号段分配记录。
     *
     * @param bizTag 非空业务键
     * @return 匹配的分配记录，未配置时为空
     */
    private LeafAllocDomain getByBizTag(String bizTag) {
        LeafAllocDomain leafAllocDomain = new LeafAllocDomain();
        leafAllocDomain.setBizTag(bizTag);
        return database().queryById(leafAllocDomain, LeafAllocDomain.class);
    }


    /**
     * 读取部署方配置的业务键，供预加载或显式取号时填充缓存。
     *
     * @return 号段表的业务键列表
     */
    @Override
    public List<String> getAllTags() {
        return ListTs.tListToListString(database().queryAll(LeafAllocDomain.class), LeafAllocDomain::getBizTag);
    }

    /**
     * 按表中配置的步长推进号段上限并读取分配结果。
     *
     * @param bizTag 已在号段表配置的业务键
     * @return 更新后的号段记录
     */
    @Transactional(rollbackFor = Exception.class)
    @Override
    public LeafAllocDomain updateMaxIdAndGetLeafAlloc(String bizTag) {
        LeafAllocDomain domain = getByBizTag(bizTag);
        domain.setMaxId(domain.getMaxId() + domain.getStep());
        database().updateById(domain, true, LeafAllocDomain.class);
        return database().queryById(domain, LeafAllocDomain.class);
    }

    /**
     * 使用预取阶段传入的号段记录执行更新，并返回数据库中的最新值。
     *
     * @param domain 包含业务键、步长和号段上限的记录
     * @return 更新后的号段记录
     */
    @Transactional(rollbackFor = Exception.class)
    @Override
    public LeafAllocDomain updateMaxIdByCustomStepAndGetLeafAlloc(LeafAllocDomain domain) {

        LeafAllocDomain leafAllocDomain = new LeafAllocDomain();
        leafAllocDomain.setBizTag(domain.getBizTag());
        long maxId = domain.getStep() + domain.getMaxId();
        leafAllocDomain.setMaxId(maxId);
        leafAllocDomain.setUpdateTime(new Date());
        database().updateById(domain, true, LeafAllocDomain.class);
        return database().queryById(domain, LeafAllocDomain.class);
    }


}
