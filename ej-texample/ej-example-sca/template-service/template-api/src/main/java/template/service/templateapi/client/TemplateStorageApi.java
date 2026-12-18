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
package template.service.templateapi.client;


import io.github.lbkones.common.header.EasyResult;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import template.service.templateapi.dto.AdviceStorageDto;

@FeignClient(name = "template-storage")
public interface TemplateStorageApi {

    @PutMapping("/advice-storage")
    EasyResult<Object> updateStorage(@RequestBody AdviceStorageDto storage);

    @GetMapping("/advice-storage/{ordCode}")
    EasyResult<AdviceStorageDto> getStorage(@PathVariable String ordCode);


    @PutMapping("/advice-storage/advice-tccFrozeStorage")
    EasyResult<AdviceStorageDto> tccFrozeStorage(@RequestBody AdviceStorageDto storage);

    @PutMapping("/advice-storage/advice-tccReduceStorage")
    EasyResult<AdviceStorageDto> tccReduceStorage(@RequestBody AdviceStorageDto storage);

    @PutMapping("/advice-storage/advice-tccCancelStorage")
    EasyResult<AdviceStorageDto> tccCancelStorage(@RequestBody AdviceStorageDto storage);
}
