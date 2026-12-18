package ${parentPackageName}.${serviceImplPackageName};

import io.github.lbkones.pure.text.StrUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import ${parentPackageName}.${controllerReqPackageName}.${domainName}ControllerReq;
import ${parentPackageName}.${entityPackageName}.${entityName};
import ${parentPackageName}.${dtoPackageName}.${entityName}Dto;
import ${parentPackageName}.${mapperPackageName}.${entityName}Mapper;
import ${parentPackageName}.${serviceInterfacePackageName}.I${domainName}Service;
import ${parentPackageName}.${mapperStructPackageName}.${mapperStructClassSimpleName};
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.mybatisplus.base.BaseServiceImpl;
import io.github.lbkones.mybatisplus.base.EQueryWrapper;
import io.github.lbkones.mybatisplus.base.EasyPageRes;
import io.github.lbkones.mybatisplus.base.PageDto;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.bean.ReflectUtil;

/**
 * ${headerDesc}
 * <p/>
 * @author ${author}
 * @since ${.now}
 */
@Service
public class ${domainName}ServiceImpl extends BaseServiceImpl<${entityName}Mapper, ${entityName}> implements I${domainName}Service {


    @Override
    public EasyPageRes pageQuery${domainName}(${domainName}ControllerReq req) {
        CheckUtils.checkByLambda(req, ${domainName}ControllerReq::getPageQuery);
        PageDto pageQuery = req.getPageQuery();
        List<List<Object>> keys = pageQuery.getKeys();
        EQueryWrapper<${entityName}> objectEQueryWrapper = new EQueryWrapper<>();
        parseKeysToQuery(keys, objectEQueryWrapper);
        boolean isDeleted = ReflectUtil.hasField(${entityName}.class, "isDeleted");
        if(isDeleted){
            objectEQueryWrapper.eq("isDeleted",0);
        }
        boolean b = ReflectUtil.hasField(${entityName}.class, "createTime");
        if(b){
            objectEQueryWrapper.orderByDesc("create_time");
        } else{
            List<FieldInfo> primaryKeyName = getPrimaryKeyName(${entityName}.class);
            FieldInfo fieldInfo = ListTs.get(primaryKeyName, 0);
            if(null != fieldInfo){
                objectEQueryWrapper.orderByDesc(fieldInfo.getFieldName());
            }
        }
        Page<${entityName}> page = page(new Page<>(pageQuery.getPageNo(), pageQuery.getPageSize()),objectEQueryWrapper);
        EasyPageRes from = EasyPageRes.from(page);
        List<${entityName}> records = from.getRecords(${entityName}.class);
        List<${entityName}Dto> dtos = list${entityName}ToDto(records);
        return from.setRecords(dtos);
    }

    public List<${entityName}Dto> list${entityName}ToDto(List<${entityName}> list) {
            return list.stream()
            .map(${mapperStructClassSimpleName}.instance::to${entityName}Dto)
            .collect(Collectors.toList());
    }

    public List<${entityName}> list${entityName}DtoToDomain(List<${entityName}Dto> list) {
                return list.stream()
                .map(${mapperStructClassSimpleName}.instance::to${entityName})
                .collect(Collectors.toList());
    }

    @Override
    public List<${entityName}Dto> getAllEnableNotDelete() {
        EQueryWrapper<${entityName}> query = new EQueryWrapper<>(${entityName}.class);
        boolean b = ReflectUtil.hasField(${entityName}.class, "isEnabled");
        boolean b2 = ReflectUtil.hasField(${entityName}.class, "isDeleted");
        if(b){
            query.eq("is_enabled", 1);
        }
        if(b2){
            query.eq("is_deleted", 0);
        }
        List<${entityName}> domainList = this.getBaseMapper().selectList(query);
        return list${entityName}ToDto(domainList);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<${entityName}Dto> save${domainName}(${domainName}ControllerReq req) {
        CheckUtils.checkByLambda(req, ${domainName}ControllerReq::get${entityName}Dtos);
        List<${entityName}Dto> dtoList = req.get${entityName}Dtos();
        List<${entityName}> newInsert = list${entityName}DtoToDomain(dtoList);

        if (!newInsert.isEmpty()) {
            CheckUtils.checkInsert(saveBatch(newInsert),"${domainName}");
        }
        return list${entityName}ToDto(newInsert);
    }


    @Override
    public List<${entityName}Dto> get${domainName}ByIds(List<String> strings) {
        if (ListTs.isEmpty(strings)) return new ArrayList<>();
        List<List<String>> partition = ListTs.partition(strings, 100);
        List<${entityName}> domainList = ListTs.newList();
        boolean b2 = ReflectUtil.hasField(${entityName}.class, "isDeleted");
        List<FieldInfo> primaryKeyName = getPrimaryKeyName(${entityName}.class);
        for (List<String> pList : partition) {
            EQueryWrapper<${entityName}> query = new EQueryWrapper<>(${entityName}.class);
            if (primaryKeyName != null && !primaryKeyName.isEmpty()) {
                FieldInfo fieldInfo = primaryKeyName.get(0);
                List<Object> inList = convertPrimaryKey(pList, fieldInfo);
                if(inList != null && !inList.isEmpty()){
                    query.in(StrUtil.toUnderlineCase(fieldInfo.getFieldName()), inList);
                    if(b2) query.eq("is_deleted", 0);
                    List<${entityName}> queryList = this.getBaseMapper().selectList(query);
                    ListTs.addAll(domainList, queryList);
                }
            }
        }
        return list${entityName}ToDto(domainList);
    }

    @Override
    public List<${entityName}Dto> publish${domainName}s(${domainName}ControllerReq req) {
        CheckUtils.checkByLambda(req,${domainName}ControllerReq::get${entityName}Dtos);
        // TODO
        return null;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<${entityName}Dto> delete${domainName}s(List<String> ids) {
        CheckUtils.checkParamNotNull(ids,"ids");
        List<${entityName}Dto> queryResList = get${domainName}ByIds(ids);
        if (ListTs.isNotEmpty(queryResList)) {
            boolean b = ReflectUtil.hasField(queryResList.get(0).getClass(), "isDeleted");
            if(b){
                for (${entityName}Dto dtoItem : queryResList) {
                    ReflectUtil.setFieldValue(dtoItem, "isDeleted",1);
                }
                ${domainName}ControllerReq req = new ${domainName}ControllerReq();
                req.set${entityName}Dtos(queryResList);
                return batchUpdate${domainName}(req);
            }else{
                for (${entityName}Dto item : queryResList) {
                    this.getBaseMapper().deleteById(item);
                }
            }
        }
        return ListTs.newList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<${entityName}Dto> batchUpdate${domainName}(${domainName}ControllerReq req) {
        CheckUtils.checkByLambda(req,${domainName}ControllerReq::get${entityName}Dtos);
        List<${entityName}Dto> dtos = req.get${entityName}Dtos();
        List<${entityName}> domainList = list${entityName}DtoToDomain(dtos);
        ${entityName}Mapper baseMapper1 = this.getBaseMapper();
        List<String> ids = ListTs.newList();
        for (${entityName} domain : domainList) {
            clearAudit(domain);
            baseMapper1.updateById(domain);
            String id = getIdValueToStr(domain);
            if(StrUtil.isNotBlank(id)){
                ids.add(id);
            }
        }
        return get${domainName}ByIds(ids);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<${entityName}Dto> copy${domainName}(${domainName}ControllerReq req) {
        CheckUtils.checkByLambda(req,${domainName}ControllerReq::get${entityName}Dtos);
        List<${entityName}Dto> domainDtos = req.get${entityName}Dtos();
        List<String> ids = list${entityName}DtoToDomain(domainDtos)
                 .stream()
                 .map(this::getIdValueToStr)
                 .collect(Collectors.toList());
        domainDtos = get${domainName}ByIds(ids);
        List<${entityName}> domainList = list${entityName}DtoToDomain(domainDtos);
        domainList.forEach(this::clearId);
        this.patchPrimaryKeys(domainList,${entityName}.class);
        req.set${entityName}Dtos(list${entityName}ToDto(domainList));
        return save${domainName}(req);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<${entityName}Dto> enableOrDisable${domainName}(${domainName}ControllerReq req) {
        CheckUtils.checkByLambda(req,${domainName}ControllerReq::get${entityName}Dtos);
        List<${entityName}Dto> dtos = req.get${entityName}Dtos();
        List<String> collect = dtos.stream().map(this::getIdValueToStr).collect(Collectors.toList());
        List<${entityName}Dto> queryResList = get${domainName}ByIds(collect);
        if (ListTs.isNotEmpty(queryResList)) {
            boolean b = ReflectUtil.hasField(queryResList.get(0).getClass(), "isEnabled");
            if(b){
                for (${entityName}Dto item : queryResList) {
                    int isEnabled = Convert.toInt(ReflectUtil.getFieldValue(item, "isEnabled"));
                    if(isEnabled == 1){
                        ReflectUtil.setFieldValue(item, "isEnabled",0);
                    }else if(isEnabled == 0){
                        ReflectUtil.setFieldValue(item, "isEnabled",1);
                    }
                }
                ${domainName}ControllerReq newReq = new ${domainName}ControllerReq();
                newReq.set${entityName}Dtos(queryResList);
                return batchUpdate${domainName}(newReq);
            }
        }
        return ListTs.newList();
    }
}