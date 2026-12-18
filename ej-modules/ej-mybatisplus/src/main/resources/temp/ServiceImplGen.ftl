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
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.common.exception.EasyException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.bean.ReflectUtil;
import java.util.Arrays;
import java.util.Objects;


/**
 * ${headerDesc}
 * <p/>
 * @author ${author}
 * @since ${.now}
 */
@Service
public class ${domainName}ServiceImpl extends BaseServiceImpl<${entityName}Mapper, ${entityName}> implements I${domainName}Service {

    // 创建时间
    private static final String CREATE_TIME = "${createTimeName}";
    // 是否启用
    private static final String IS_ENABLED = "${isEnabledName}";
    // 第一位有效，第二位无效
    private static final Object[] IS_ENABLED_VALID = new Object[]{${isEnabledValid},${isEnabledNotValid}};
    // 删除
    private static final String IS_DELETED = "${isDeletedName}";
    // 第一位有效，第二位无效
    private static final Object[] IS_DELETED_VALID = new Object[]{${isDeletedValid},${isDeletedNotValid}};


    @Override
    public EasyPageRes pageQuery${domainName}(${domainName}ControllerReq req) {
        CheckUtils.checkByLambda(req, ${domainName}ControllerReq::getPageQuery);
        PageDto pageQuery = req.getPageQuery();
        List<List<Object>> keys = pageQuery.getKeys();
        EQueryWrapper<${entityName}> objectEQueryWrapper = new EQueryWrapper<>();
        parseKeysToQuery(keys, objectEQueryWrapper);
        boolean isDeleted = ReflectUtil.hasField(${entityName}.class, IS_DELETED);
        if(isDeleted){
            objectEQueryWrapper.eq(IS_DELETED,IS_DELETED_VALID[0]);
        }
        boolean b = ReflectUtil.hasField(${entityName}.class, CREATE_TIME);
        if(b){
            objectEQueryWrapper.orderByDesc(CREATE_TIME);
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
        List<${entityName}Dto> dtos = list${entityName}ToDto(records,true);
        return from.setRecords(dtos);
    }

    @Override
    public List<${entityName}Dto> list${entityName}ToDto(List<${entityName}> list,boolean fieldExtension) {
        List<${entityName}Dto> collect = list.stream()
            .map(${mapperStructClassSimpleName}.instance::to${entityName}Dto)
            .collect(Collectors.toList());

        return collect;
    }

    public List<${entityName}> list${entityName}DtoToDomain(List<${entityName}Dto> list) {
                return list.stream()
                .map(${mapperStructClassSimpleName}.instance::to${entityName})
                .collect(Collectors.toList());
    }

    @Override
    public List<${entityName}Dto> list(List<List<Object>> keys) {
        EQueryWrapper<${entityName}> query = new EQueryWrapper<>(${entityName}.class);
        boolean b = ReflectUtil.hasField(${entityName}.class, IS_ENABLED);
        boolean b2 = ReflectUtil.hasField(${entityName}.class, IS_DELETED);
        if (b) {
            query.eq(IS_ENABLED, IS_ENABLED_VALID[0]);
        }
        if (b2) {
            query.eq(IS_DELETED, IS_DELETED_VALID[0]);
        }
        parseKeysToQuery(keys, query);
        List<${entityName}> domainList = this.getBaseMapper().selectList(query);
        return list${entityName}ToDto(domainList,true);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<${entityName}Dto> save${domainName}(${domainName}ControllerReq req) {
        CheckUtils.checkByLambda(req, ${domainName}ControllerReq::get${entityName}Dtos);
        List<${entityName}Dto> dtoList = req.get${entityName}Dtos();
        List<${entityName}> newInsert = list${entityName}DtoToDomain(dtoList);

        if (!newInsert.isEmpty()) {
            try{
                CheckUtils.checkInsert(saveBatch(newInsert),"${domainName}");
            }catch(DuplicateKeyException exception){
                throw new EasyException(BusCode.A00065);
            }
        }
        return list${entityName}ToDto(newInsert,true);
    }


    @Override
    public List<${entityName}Dto> get${domainName}ByIds(List<String> strings) {
        if (ListTs.isEmpty(strings)) return new ArrayList<>();
        List<List<String>> partition = ListTs.partition(strings, 100);
        List<${entityName}> domainList = ListTs.newList();
        boolean b2 = ReflectUtil.hasField(${entityName}.class, IS_DELETED);
        List<FieldInfo> primaryKeyName = getPrimaryKeyName(${entityName}.class);
        for (List<String> pList : partition) {
            EQueryWrapper<${entityName}> query = new EQueryWrapper<>(${entityName}.class);
            if (primaryKeyName != null && !primaryKeyName.isEmpty()) {
                FieldInfo fieldInfo = primaryKeyName.get(0);
                List<Object> inList = convertPrimaryKey(pList, fieldInfo);
                if(inList != null && !inList.isEmpty()){
                    query.in(StrUtil.toUnderlineCase(fieldInfo.getFieldName()), inList);
                    if(b2) query.eq(IS_DELETED, IS_DELETED_VALID[0]);
                    List<${entityName}> queryList = this.getBaseMapper().selectList(query);
                    ListTs.addAll(domainList, queryList);
                }
            }
        }
        return list${entityName}ToDto(domainList,true);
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
            boolean b = ReflectUtil.hasField(queryResList.get(0).getClass(), IS_DELETED);
            if(b){
                for (${entityName}Dto dtoItem : queryResList) {
                    ReflectUtil.setFieldValue(dtoItem, IS_DELETED,IS_DELETED_VALID[1]);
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
        if(ListTs.isEmpty(get${domainName}ByIds(ListTs.mapToList(domainList, this::getIdValueToStr)))){
            throw new EasyException(BusCode.A00012);
        }
        for (${entityName} domain : domainList){
            clearAudit(domain);
            try{
                baseMapper1.updateById(domain);
            }catch (DuplicateKeyException e){
                throw new EasyException(BusCode.A00065);
            }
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
        req.set${entityName}Dtos(list${entityName}ToDto(domainList,true));
        return save${domainName}(req);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public List<${entityName}Dto> enableOrDisable${domainName}(${domainName}ControllerReq req) {
        CheckUtils.checkByLambda(req,${domainName}ControllerReq::get${entityName}Dtos);
        List<String> collect = list${entityName}DtoToDomain(req.get${entityName}Dtos())
                        .stream().map(this::getIdValueToStr).collect(Collectors.toList());
        List<${entityName}Dto> queryResList = get${domainName}ByIds(collect);
        if (ListTs.isNotEmpty(queryResList)) {
            boolean b = ReflectUtil.hasField(queryResList.get(0).getClass(), IS_ENABLED);
            if(b){
                for (${entityName}Dto item : queryResList) {
                    Arrays.stream(IS_ENABLED_VALID)
                        .filter(e -> !Objects.equals(ReflectUtil.getFieldValue(item, IS_ENABLED), e))
                        .findFirst()
                        .ifPresent(o -> ReflectUtil.setFieldValue(item, IS_ENABLED, o));
                }
                ${domainName}ControllerReq newReq = new ${domainName}ControllerReq();
                newReq.set${entityName}Dtos(queryResList);
                return batchUpdate${domainName}(newReq);
            }
        }
        return ListTs.newList();
    }
}