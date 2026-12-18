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
package ej.spring.boot.starter.test.bootstartertest.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.dbaccess.orm.IDBAccess;
import io.github.lbkones.dbaccess.domain.SysLogRecord;
import io.github.lbkones.log.RequestLog;
import io.github.lbkones.idempotent.WebIdempotent;
import io.github.lbkones.seed.CommonKey;
import io.github.lbkones.sentinel.annotation.FlowDegradeResource;
import ej.spring.boot.starter.test.bootstartertest.mapper.SysLogRecordMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CachePut;
import org.springframework.web.bind.annotation.*;

import jakarta.annotation.Resource;

import java.util.Date;
import java.util.List;

/**
 * 演示通过普通 Starter 写入 H2 日志、查询以及更新缓存。数据源与缓存生命周期由容器管理。
 *
 * @author bokun.li
 * @date 2025-05
 */
@Slf4j
@RestController
public class TestController {

    @Resource
    IDBAccess dbAccess;

    @Autowired
    SysLogRecordMapper sysLogRecordMapper;

    @Autowired
    CacheManager cacheManager;

    @RequestMapping("hello")
    @RequestLog(tag = "test", tagDesc = "hello-test")
    public EasyResult<String> getEasyResult() {

        log.info("this a test hello~~");
        return EasyResult.ok("hello wolrd");
    }

    /**
     * 分配日志主键并保存请求内容，通过主键读取数据库实际保存的记录。
     *
     * @param sysLogRecord 请求提交的日志，覆盖其主键和创建时间
     * @return 保存后重新读取的记录
     */
    @PostMapping("saveLog")
    @RequestLog
    @WebIdempotent
    @FlowDegradeResource(value = "testSaveLog", flowCount = 50)
    public EasyResult<SysLogRecord> saveLog(@RequestBody SysLogRecord sysLogRecord) {

        sysLogRecord.setId(CommonKey.gennerString());
        sysLogRecord.setCreateDate(new Date());
        /*
         * 当前 ORM 的 save 返回实体。业务响应仍从数据库读取，以覆盖列转换与默认值。
         */
        dbAccess.save(sysLogRecord, SysLogRecord.class);
        return EasyResult.ok(dbAccess.queryById(sysLogRecord, SysLogRecord.class));
    }

    @RequestMapping("querySysLogRecord")
    public EasyResult<String> querySysLogRecord() {
        LambdaQueryWrapper<SysLogRecord> lambdaQueryWrapper = new LambdaQueryWrapper<>();
        List<SysLogRecord> sysLogRecords = sysLogRecordMapper.selectList(lambdaQueryWrapper);
        log.info("this a test hello~~");
        return EasyResult.ok(JacksonUtil.toJson(sysLogRecords));
    }


    /**
     * 保存示例数据后更新缓存，沿用接口原有的缓存键和记录顺序。
     *
     * @param name 缓存键
     * @return 本次写入的五条日志
     */
    @CachePut(cacheNames = SysConstant.PARAM_PREFIX, key = "#name")
    @RequestMapping("/cache/{name}")
    public EasyResult<List<SysLogRecord>> querySysLogRecord(@PathVariable(name = "name") String name) {
        List<SysLogRecord> list = getList(5);
        dbAccess.save(list, SysLogRecord.class);

        Cache ttt = cacheManager.getCache("ttt");
        ttt.put("test", list.get(0));
        return EasyResult.ok(list);
    }

    List<SysLogRecord> getList(int i) {
        List<SysLogRecord> list = ListTs.newArrayList();
        for (int j = 0; j < i; j++) {
            String s = CommonKey.gennerString();
            SysLogRecord sysLogRecord = new SysLogRecord();
            sysLogRecord.setId(s);
            sysLogRecord.setStatus("1");
            sysLogRecord.setRemark("remark test" + j);
            sysLogRecord.setTag("tag test" + j);
            sysLogRecord.setParams("params test" + j);
            sysLogRecord.setTagDesc("tagDesc test" + j);
            sysLogRecord.setCreateDate(new Date());
            sysLogRecord.setTraceId("traceId" + j);
            sysLogRecord.setProcessTime(String.valueOf(j * 2));
            sysLogRecord.setErrorInfo("error into test" + j);
            sysLogRecord.setOperateCode("operate code " + j);
            sysLogRecord.setOperateName("operate name" + j);
            sysLogRecord.setTargetId("target id" + j);
            sysLogRecord.setTargetId2("target id2" + j);
            list.add(sysLogRecord);
        }
        return list;
    }
}
