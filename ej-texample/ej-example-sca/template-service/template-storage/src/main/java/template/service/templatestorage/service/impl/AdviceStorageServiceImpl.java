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
package template.service.templatestorage.service.impl;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import template.service.templatestorage.domains.AdviceStorage;
import template.service.templatestorage.mapper.AdviceStorageMapper;
import template.service.templatestorage.service.AdviceStorageService;

@Service
public class AdviceStorageServiceImpl extends ServiceImpl<AdviceStorageMapper, AdviceStorage> implements AdviceStorageService {

    @Override
    @Transactional
    public boolean decreaseCount(String ordCode, int quantity) {
        // 库存扣减（带乐观锁）
        UpdateWrapper<AdviceStorage> updateWrapper = new UpdateWrapper<>();
        updateWrapper.eq("ORD_CODE", ordCode)
                     .ge("COUNT", quantity); // 确保库存充足
        
        AdviceStorage storage = new AdviceStorage();
        storage.setOrdCode(ordCode);
        storage.setCount(-quantity); // 负数表示扣减
        
        return update(updateWrapper.setSql("COUNT = COUNT - " + quantity));
    }
}