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
package ${packageName};

<#list importList as imp>
import ${imp};
</#list>
import io.github.lbkones.common.header.EasyResult;
import io.github.lbkones.jpa.base.BaseController;
import io.github.lbkones.sentinel.annotation.FlowDegradeResource;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import jakarta.annotation.Resource;
import java.util.List;
import java.util.Map;
import io.swagger.v3.oas.annotations.Operation;

/**
 * 提供 ${domainName} 的分页、批量读写和状态变更入口。
 * 业务事务由注入的服务划定，响应按框架统一格式返回。
 */
<#list annotationList as anno>
@${anno}
</#list>
@RestController
@RequestMapping("${firstLowDomainName}")
public class ${domainName}Controller extends BaseController {

    @Resource
    private I${domainName}Service i${domainName}Service;

    /**
     * 查询分页结果，排序和筛选由服务层处理。
     *
     * @param ${firstLowDomainName}Dto 分页与查询条件
     * @return 记录列表和总数
     */
    @Operation(summary = "获取${genDomainName}列表")
    @PostMapping("get${domainName}List")
    @FlowDegradeResource(value = "get${domainName}List")
    public EasyResult<Map<String, Object>> get${domainName}List(
            @RequestBody ${domainName}Dto ${firstLowDomainName}Dto) {
        return EasyResult.ok(i${domainName}Service.get${domainName}List(${firstLowDomainName}Dto));
    }

    /**
     * 在同一事务内保存通过校验的新增记录。
     *
     * @param ${firstLowDomainName}Dtos 待新增的记录
     * @return 已保存的记录
     */
    @Operation(summary = "保存${genDomainName}")
    @PostMapping("save${domainName}")
    @FlowDegradeResource(value = "save${domainName}")
    public EasyResult<List<${domainName}Dto>> save${domainName}(
            @RequestBody List<${domainName}Dto> ${firstLowDomainName}Dtos) {
        return EasyResult.ok(i${domainName}Service.save${domainName}(${firstLowDomainName}Dtos));
    }

    /**
     * 按主键和版本批量修改记录。
     *
     * @param ${firstLowDomainName}Dtos 带版本的修改记录
     * @return 更新后的记录
     */
    @Operation(summary = "修改${genDomainName}")
    @PostMapping("update${domainName}")
    @FlowDegradeResource(value = "update${domainName}")
    public EasyResult<List<${domainName}Dto>> update${domainName}(
            @RequestBody List<${domainName}Dto> ${firstLowDomainName}Dtos) {
        return EasyResult.ok(i${domainName}Service.update${domainName}(${firstLowDomainName}Dtos));
    }

    /**
     * 按主键批量删除记录。
     *
     * @param ${firstLowDomainName}Dtos 待删除的记录
     * @return 受影响的主键
     */
    @Operation(summary = "删除${genDomainName}")
    @PostMapping("delete${domainName}")
    @FlowDegradeResource(value = "delete${domainName}")
    public EasyResult<List<String>> delete${domainName}(
            @RequestBody List<${domainName}Dto> ${firstLowDomainName}Dtos) {
        return EasyResult.ok(i${domainName}Service.delete${domainName}(${firstLowDomainName}Dtos));
    }

    /**
     * 批量变更记录的启用状态。
     *
     * @param ${firstLowDomainName}Dtos 主键和目标状态
     * @return 受影响的主键
     */
    @Operation(summary = "启用和禁用${genDomainName}")
    @PostMapping("enableOrDisabled${domainName}")
    @FlowDegradeResource(value = "enableOrDisabled${domainName}")
    public EasyResult<List<String>> enableOrDisabled${domainName}(
            @RequestBody List<${domainName}Dto> ${firstLowDomainName}Dtos) {
        return EasyResult.ok(i${domainName}Service.enableOrDisabled${domainName}(${firstLowDomainName}Dtos));
    }

    /**
     * 按主键列表读取记录。
     *
     * @param ${firstLowDomainName}Ids 需要查询的主键
     * @return 匹配的记录
     */
    @Operation(summary = "根据主键集合获取${genDomainName}")
    @PostMapping("get${domainName}ByIds")
    @FlowDegradeResource(value = "get${domainName}ByIds")
    public EasyResult<List<${domainName}Dto>> get${domainName}ByIds(
            @RequestBody List<String> ${firstLowDomainName}Ids) {
        return EasyResult.ok(i${domainName}Service.get${domainName}ByIds(${firstLowDomainName}Ids));
    }
}
