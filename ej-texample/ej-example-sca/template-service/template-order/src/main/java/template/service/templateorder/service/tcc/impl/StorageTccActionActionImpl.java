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
package template.service.templateorder.service.tcc.impl;

import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.scseata.BaseTccAction;
import org.apache.seata.rm.tcc.api.BusinessActionContext;
import org.apache.seata.rm.tcc.api.BusinessActionContextParameter;
import org.apache.seata.rm.tcc.api.LocalTCC;
import org.apache.seata.rm.tcc.api.TwoPhaseBusinessAction;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import template.service.templateapi.client.TemplateStorageApi;
import template.service.templateapi.dto.AdviceStorageDto;
import template.service.templateorder.domains.AdviceOrder;
import template.service.templateorder.service.tcc.StorageTccAction;

@LocalTCC
@Service
public class StorageTccActionActionImpl extends BaseTccAction implements StorageTccAction {
    @Autowired
    TemplateStorageApi templateStorageApi;

    @Override
    @Transactional(rollbackFor = Exception.class)
    @TwoPhaseBusinessAction(name = "tcc-storage-action", commitMethod = "commit", rollbackMethod = "cancel", useTCCFence = true)
    public EasyResult<Object> prepare(BusinessActionContext _context, @BusinessActionContextParameter("advice") AdviceOrder adviceOrder) {
        BusinessActionContext context = getOrCreateContext(_context, e -> {
            putContext(e, "advice", adviceOrder);
            return e;
        });
        return prepareCallback(() -> {
            try {
                String s = "storage-prepare";
                if (lock(context)) {
                    logTx(context, s);
                    String ordCode = adviceOrder.getOrdCode();
                    AdviceStorageDto adviceStorageDto = new AdviceStorageDto();
                    adviceStorageDto.setOrdCode(ordCode);
                    adviceStorageDto.setFrozeAmount(adviceOrder.getNum());
                    adviceStorageDto.setCount(adviceOrder.getNum());
                    EasyResult<AdviceStorageDto> adviceStorageDtoEasyResult = templateStorageApi.tccFrozeStorage(adviceStorageDto);
                    CheckUtils.checkRpcRes(adviceStorageDtoEasyResult);
//                putContext(context, "advice", adviceOrder);
                }

            } finally {
                unLock(context);
            }
            return null;
        }, () -> this.commit(context));
    }

    @Override
    public EasyResult<Object> commit(BusinessActionContext context) {
        logTx(context, "storage-commit");
        AdviceOrder advice2 = context.getActionContext("advice", AdviceOrder.class);
        if (null != advice2) {
            AdviceStorageDto adviceStorageDto = new AdviceStorageDto();
            adviceStorageDto.setOrdCode(advice2.getOrdCode());
            adviceStorageDto.setFrozeAmount(advice2.getNum());
            adviceStorageDto.setCount(advice2.getNum());
            EasyResult<AdviceStorageDto> adviceStorageDtoEasyResult = templateStorageApi.tccReduceStorage(adviceStorageDto);
            CheckUtils.checkRpcRes(adviceStorageDtoEasyResult);
        }
        return null;
    }

    @Override
    public EasyResult<Object> cancel(BusinessActionContext context) {
        logTx(context, "storage-cancel");
        AdviceOrder advice2 = context.getActionContext("advice", AdviceOrder.class);
        if (null != advice2) {
            AdviceStorageDto adviceStorageDto = new AdviceStorageDto();
            adviceStorageDto.setOrdCode(advice2.getOrdCode());
            adviceStorageDto.setFrozeAmount(advice2.getNum());
            adviceStorageDto.setCount(advice2.getNum());
            EasyResult<AdviceStorageDto> adviceStorageDtoEasyResult = templateStorageApi.tccCancelStorage(adviceStorageDto);
            CheckUtils.checkRpcRes(adviceStorageDtoEasyResult);
        }

        return null;
    }
}
