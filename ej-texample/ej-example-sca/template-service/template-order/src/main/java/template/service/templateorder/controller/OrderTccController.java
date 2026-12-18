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
package template.service.templateorder.controller;


import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.sauth.annotations.NoLogin;
import io.github.lbkones.seed.CommonKey;
import org.apache.seata.rm.tcc.api.BusinessActionContext;
import org.apache.seata.spring.annotation.GlobalTransactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import template.service.templateorder.domains.AdviceOrder;
import template.service.templateorder.service.AdviceOrderService;
import template.service.templateorder.service.tcc.AccountTccAction;
import template.service.templateorder.service.tcc.StorageTccAction;

import jakarta.validation.Valid;

/**
 * OrderTccController
 * tcc测试
 *
 * @author bokun.li
 * @date 2025/6/27
 */
@RestController
@RequestMapping("/tcc-advice-order")
public class OrderTccController {

    @Autowired
    AccountTccAction accountTccAction;

    @Autowired
    StorageTccAction storageTccAction;


    @Autowired
    AdviceOrderService adviceOrderService;

    @NoLogin
    @PostMapping("/tcc-create")
    @Transactional(rollbackFor = Exception.class)
    @GlobalTransactional(name = "tcc-localTccCreate")
    public EasyResult<Object> localTccCreate(@Valid @RequestBody AdviceOrder adviceOrder) {

        try {
            Easy4j.info("localTccCreate--->,{}" + Thread.currentThread().getName());
            // 划帐
            accountTccAction.prepare(null, adviceOrder);

            // 减库存
            storageTccAction.prepare(null, adviceOrder);

            // 生成订单信息
            adviceOrder.setOrderNo(CommonKey.gennerString());
            adviceOrderService.save(adviceOrder);
        } catch (Exception e) {
            Easy4j.error("error-localTccCreate--->,{},{}" + Thread.currentThread().getName(), e.getMessage());
            throw e;
        }
        return EasyResult.ok(null);
    }


}
