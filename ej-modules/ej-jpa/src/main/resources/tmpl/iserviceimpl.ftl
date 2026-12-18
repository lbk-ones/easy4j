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
import io.github.lbkones.pure.bean.BeanUtil;
import io.github.lbkones.pure.bean.LambdaUtil;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.jpa.base.BaseEntity;
import io.github.lbkones.seed.CommonKey;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.transaction.annotation.Transactional;
import jakarta.annotation.Resource;
import jakarta.persistence.Id;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import io.github.lbkones.jpa.page.SortDto;

/**
 * 实现 ${domainName} 的查询和事务写入，使用 JPA 实体的审计字段与乐观锁版本。
 */
<#list annotationList as anno>
@${anno}
</#list>
public class ${interfaceImplName} extends BaseService<${domainName}Dao,String,${domainName}> implements ${interfaceName} {
    public static Class<${domainName}> clazz = ${domainName}.class;

    @Override
    public Map<String,Object> get${domainName}List(${domainName}Dto ${firstLowDomainName}Dto) {
        isEmptyThrow(${firstLowDomainName}Dto, "A00004");
        Map<String,Object> res = MapUtil.newHashMap();
        List<SortDto> sortDtoList = ListTs.newArrayList();
        List<SortDto> ${firstLowDomainName}DtoSortDtoList = ${firstLowDomainName}Dto.getSortDtoList();
        if(ListTs.isNotEmpty(${firstLowDomainName}DtoSortDtoList)){
            sortDtoList.addAll(${firstLowDomainName}DtoSortDtoList);
        }else{
            String ordStr = "";
            // from createTime
            if (BaseEntity.class.isAssignableFrom(clazz)) {
                ordStr = LambdaUtil.getFieldName(${domainName}::getCreateTime);
            }else{
                // get id
                Field[] fields = ReflectUtil.getFields(clazz, e -> e.isAnnotationPresent(Id.class));
                ordStr = fields[0].getName();
            }
            SortDto sortDto = new SortDto();
            sortDto.setOrderField(ordStr);
            sortDto.setOrderType("desc");
            sortDtoList.add(sortDto);
        }

        String searchKey = ${firstLowDomainName}Dto.getSearchKey();
        int recordStatus = ${firstLowDomainName}Dto.getRecordStatus() == 4?3:${firstLowDomainName}Dto.getRecordStatus();
        // filter
        Specification<${domainName}> specification = new Specification<${domainName}>() {

            @Override
            public Predicate toPredicate(Root<${domainName}> root, CriteriaQuery<?> query, CriteriaBuilder cb) {
                // TODO 查询条件待定
                List<Predicate> predicates = ListTs.mutableListOf();
                if(StrUtil.isNotBlank(searchKey)){
                    // like
                    Predicate name = cb.like(root.get("xx").as(String.class), like(searchKey));
                    // =
                    Predicate appCode = cb.equal(root.get("xx").as(String.class), searchKey);
                    predicates.add(cb.or(name,appCode));
                }
                // 启用的和禁用的都查出来
                if(recordStatus == 2){
                    predicates.add(cb.ge(root.get("isEnabled").as(Integer.class), 0));
                    // 全部
                }else if (recordStatus != 3){
                    // 指定查
                    predicates.add(cb.equal(root.get("isEnabled").as(Integer.class), recordStatus));
                }
                if(predicates.isEmpty()){
                    return null;
                }
                Predicate[] pre = new Predicate[predicates.size()];
                return cb.and(predicates.toArray(pre));
            }
        };
        Page<${domainName}Dto> byPage = this.findByPage(${firstLowDomainName}Dto, specification, ${domainName}Dto.class, sortDtoList.toArray(new SortDto[]{}));
        res.put("list",byPage.getContent());
        res.put("totals",byPage.getTotalElements());
        return res;
    }


    /**
     * 校验并保存新增记录。批量提交中的任一写入失败都会触发事务回滚。
     *
     * @param ${firstLowDomainName}Dtos 待保存的非空记录列表
     * @return 保存后的记录列表
     */
    @Override
    @Transactional
    public List<${domainName}Dto> save${domainName}(List<${domainName}Dto> ${firstLowDomainName}Dtos) {
        isEmptyThrow(${firstLowDomainName}Dtos, "A00004");
        List<${domainName}Dto> res = new ArrayList<>();
        for (${domainName}Dto ${firstLowDomainName}Dto : ${firstLowDomainName}Dtos) {
            ${domainName} ${firstLowDomainName} = ReflectUtil.newInstance(${domainName}.class);
            ${firstLowDomainName}Dto.toNewEntityValidate();
            BeanUtil.copyProperties(${firstLowDomainName}Dto, ${firstLowDomainName});
            ${firstLowDomainName}.setId(CommonKey.gennerString());
            ${firstLowDomainName}.setVersion(1);
            ${firstLowDomainName}.setIsEnabled(1);
            /*
             * 审计时间使用本地时间，由服务端填充，不接受客户端传入的创建时间。
             */
            ${firstLowDomainName}.setCreateTime(LocalDateTime.now());
            res.add(this.baseSaveReturnDto(${firstLowDomainName}, ${firstLowDomainName}Dto));
        }
        return res;
    }

    @Override
    @Transactional
    public List<${domainName}Dto> update${domainName}(List<${domainName}Dto> ${firstLowDomainName}Dtos) {
        isEmptyThrow(${firstLowDomainName}Dtos, "A00004");
        for (${domainName}Dto ${firstLowDomainName}Dto : ${firstLowDomainName}Dtos) {
            String dtoId = getDtoId(${firstLowDomainName}Dto);
            int version = getDtoVersion(${firstLowDomainName}Dto);
            ${domainName} ${firstLowDomainName} = this.updateById(${firstLowDomainName}Dto, dtoId, version);
            BeanUtil.copyProperties(${firstLowDomainName},${firstLowDomainName}Dto);
        }
        return ${firstLowDomainName}Dtos;
    }

    @Override
    @Transactional
    public List<String> delete${domainName}(List<${domainName}Dto> ${firstLowDomainName}Dtos) {
        isEmptyThrow(${firstLowDomainName}Dtos, "A00004");
        List<String> collect = ${firstLowDomainName}Dtos.stream().map(this::getDtoId).distinct().collect(Collectors.toList());
        boolean b = deleteByIds(collect, false);
        isTrueThrow(!b, "A00019");
        return collect;
    }

    @Override
    @Transactional
    public List<String> enableOrDisabled${domainName}(List<${domainName}Dto> ${firstLowDomainName}Dtos) {
        isEmptyThrow(${firstLowDomainName}Dtos, "A00004");
        List<String> collect = ${firstLowDomainName}Dtos.stream().map(this::getDtoId).distinct().collect(Collectors.toList());
        enableOrDisabled(collect);
        return collect;
    }
	
	@Override
    public List<${domainName}Dto> get${domainName}ByIds(List<String> ${firstLowDomainName}Ids) {
        List<${domainName}> allById = this.daoRepository.findAllById(${firstLowDomainName}Ids);
        if (ListTs.isNotEmpty(allById)) {
            List<${domainName}Dto> ${firstLowDomainName}Dtos = new ArrayList<>();
            for (${domainName} ${firstLowDomainName} : allById) {
                ${domainName}Dto ${firstLowDomainName}Dto = new ${domainName}Dto();
                BeanUtil.copyProperties(${firstLowDomainName},${firstLowDomainName}Dto);
                ${firstLowDomainName}Dtos.add(${firstLowDomainName}Dto);
            }
            return ${firstLowDomainName}Dtos;
        }
        return null;
    }
}
