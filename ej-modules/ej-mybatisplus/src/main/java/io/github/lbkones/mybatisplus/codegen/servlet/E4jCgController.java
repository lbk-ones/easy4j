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
package io.github.lbkones.mybatisplus.codegen.servlet;

import io.github.lbkones.pure.net.ConnectionString;
import java.io.File;
import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;

import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.collection.ArrayUtil;
import io.github.lbkones.pure.math.RandomUtil;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.spring.SpringUtil;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.base.starter.env.Easy4j;
import io.github.lbkones.pure.system.PackageScanner;
import io.github.lbkones.pure.system.SysConstant;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.common.utils.servletmvc.MethodType;
import io.github.lbkones.common.utils.servletmvc.SRes;
import io.github.lbkones.common.utils.servletmvc.UMapping;
import io.github.lbkones.common.utils.servletmvc.UParam;
import io.github.lbkones.dbaccess.TempDataSource;
import io.github.lbkones.dbaccess.dialect.DialectFactory;
import io.github.lbkones.dbaccess.dialect.Dialect;
import io.github.lbkones.dbaccess.dll.op.meta.DatabaseColumnMetadata;
import io.github.lbkones.dbaccess.dll.op.meta.TableMetadata;
import io.github.lbkones.dbaccess.helper.JdbcHelper;
import io.github.lbkones.mybatisplus.audit.AutoAudit;
import io.github.lbkones.mybatisplus.codegen.AutoGen;
import io.github.lbkones.mybatisplus.codegen.GenDto;
import io.github.lbkones.mybatisplus.codegen.GlobalGenConfig;
import io.github.lbkones.mybatisplus.codegen.MultiGenDto;
import io.github.lbkones.mybatisplus.codegen.db.DbGenSetting;
import io.github.lbkones.mybatisplus.codegen.servlet.ast.ClassApi;
import io.github.lbkones.mybatisplus.codegen.servlet.ast.ClassField;
import io.github.lbkones.mybatisplus.codegen.servlet.ast.ClassParseResult;
import io.github.lbkones.mybatisplus.codegen.servlet.ast.JavaClassParser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

import javax.sql.DataSource;
import java.util.stream.Collectors;

public class E4jCgController {


    /**
     * 读取指定连接或应用数据源的表清单，返回供生成表单使用的分项信息。
     *
     * @param dbUrlStr 外部 JDBC 简写，为空时使用应用数据源
     * @param dbUrlUserName 可选的外部用户名
     * @param dbUrlPassword 可选的外部密码
     * @return 表清单与生成配置
     * @throws RuntimeException 数据库元数据读取失败
     */
    @UMapping(url = "/init", method = MethodType.POST)
    public SRes init(@UParam String dbUrlStr, @UParam String dbUrlUserName,
                     @UParam String dbUrlPassword) {
        StandRes standRes = new StandRes();
        String dbUrl = Easy4j.getProperty(SysConstant.DB_URL_STR);
        String userName = Easy4j.getProperty(SysConstant.DB_USER_NAME);
        String password = Easy4j.getProperty(SysConstant.DB_USER_PASSWORD);
        boolean externalUrl = false;
        if (StrUtil.isNotBlank(dbUrlStr)) {
            externalUrl = true;
            ConnectionString external = ConnectionString.parse(dbUrlStr).withDefaults(
                    StrUtil.blankToDefault(dbUrlUserName, userName),
                    StrUtil.blankToDefault(dbUrlPassword, password));
            dbUrl = external.url();
            userName = external.username();
            password = external.password();
        }
        standRes.setUrl(dbUrl);
        standRes.setUsername(userName);
        standRes.setPassword(password);
        standRes.setExclude("");
        standRes.setParentPackageName(Easy4j.mainClassPath);
        standRes.setProjectAbsolutePath(System.getProperty("user.dir"));
        standRes.setDeleteIfExists(false);
        standRes.setAuthor("easy4j");
        standRes.setForceDelete(false);
        Connection connection = null;
        try {
            DataSource dataSource = null;
            if (externalUrl) {
                dataSource = new TempDataSource(new ConnectionString(dbUrl, userName, password));
            } else {
                dataSource = SpringUtil.getBean(DataSource.class);
            }
            connection = dataSource.getConnection();
            Dialect dialect = DialectFactory.get(connection);
            List<TableMetadata> allTableInfoByTableType = dialect.getAllTableInfoByTableTypeNoCache(null, new String[]{"TABLE"});
            List<String> collect = allTableInfoByTableType
                    .stream()
                    .map(TableMetadata::getTableName)
                    .collect(Collectors.toList());

            standRes.setAllTables(collect);
        } catch (SQLException e) {
            throw new RuntimeException(e);
        } finally {
            JdbcHelper.close(connection);
        }
        return SRes.success(standRes);
    }

    /**
     * 预览
     */
    @UMapping(url = "/db/preview", method = MethodType.POST)
    public SRes preview(StandRes form) {
        return genOrPreview(form, true);
    }

    /**
     * 先统一解析表单中的数据库简写，再执行预览和实际生成共用的参数校验。
     *
     * @param standRes 生成表单，可使用连接简写或分项
     * @param isPreview 为 true 时只返回预览内容
     * @return 校验失败信息或生成结果
     */
    private SRes genOrPreview(StandRes standRes, boolean isPreview) {
        ConnectionString connection = ConnectionString.parse(standRes.getUrl())
                .withDefaults(standRes.getUsername(), standRes.getPassword());
        String url = connection.url();
        String username = connection.username();
        String password = connection.password();
        SRes error = validateRequired(
                new RequiredField("url", url),
                new RequiredField("username", username));
        if (error != null) {
            return error;
        }
        if (password == null) {
            return SRes.error("password is required");
        }
        String tablePrefix = standRes.getTablePrefix();
        List<String> exclude = ListTs.asList(standRes.getExclude().split(SP.COMMA));
        String removeTablePrefix = standRes.getRemoveTablePrefix();
        String parentPackageName = standRes.getParentPackageName();
        String projectAbsolutePath = standRes.getProjectAbsolutePath();
        String urlPrefix = standRes.getUrlPrefix();
        boolean isDeleteIfExists = standRes.isDeleteIfExists();
        String headerDesc = standRes.getHeaderDesc();
        String author = standRes.getAuthor();
        String entityPackageName = standRes.getEntityPackageName();
        String controllerPackageName = standRes.getControllerPackageName();
        String controllerReqPackageName = standRes.getControllerReqPackageName();
        String dtoPackageName = standRes.getDtoPackageName();
        String mapperPackageName = standRes.getMapperPackageName();
        String mapperXmlPackageName = standRes.getMapperXmlPackageName();
        String serviceInterfacePackageName = standRes.getServiceInterfacePackageName();
        String serviceImplPackageName = standRes.getServiceImplPackageName();
        boolean isGenMapperXml = standRes.isGenMapperXml();
        boolean isGenMapper = standRes.isGenMapper();
        boolean isGenEntity = standRes.isGenEntity();
        boolean isGenService = standRes.isGenService();
        boolean isGenServiceImpl = standRes.isGenServiceImpl();
        boolean isGenController = standRes.isGenController();
        boolean isGenControllerReq = standRes.isGenControllerReq();
        boolean isGenMapStruct = standRes.isGenMapStruct();
        boolean isGenDto = standRes.isGenDto();
        if (isGenController && StrUtil.isBlank(urlPrefix)) {
            return SRes.error("urlPrefix is not null ");
        }
        GenDto globalGenConfig1 = new GenDto()
                .setAuthor(author)
                .setHeaderDesc(headerDesc)
                .setParentPackageName(parentPackageName)
                .setProjectAbsolutePath(projectAbsolutePath)
                .setUrlPrefix(urlPrefix)
                .setDeleteIfExists(isDeleteIfExists)
                .setEntityPackageName(entityPackageName)
                .setControllerPackageName(controllerPackageName)
                .setControllerReqPackageName(controllerReqPackageName)
                .setDtoPackageName(dtoPackageName)
                .setMapperPackageName(mapperPackageName)
                .setMapperXmlPackageName(mapperXmlPackageName)
                .setServiceInterfacePackageName(serviceInterfacePackageName)
                .setMapperStructClassSimpleName(standRes.getMapperStructClassSimpleName())
                .setMapperStructPackageName(standRes.getMapperStructPackageName())
                .setServiceImplPackageName(serviceImplPackageName)
                .setCreateTimeName(StrUtil.toCamelCase(StrUtil.toUnderlineCase(standRes.getCreateTimeName())))
                .setIsDeletedName(StrUtil.toCamelCase(StrUtil.toUnderlineCase(standRes.getIsDeletedName())))
                .setIsEnabledName(StrUtil.toCamelCase(StrUtil.toUnderlineCase(standRes.getIsEnabledName())))
                .setIsDeletedValid(standRes.getIsDeletedValid())
                .setIsDeletedNotValid(standRes.getIsDeletedNotValid())
                .setIsEnabledValid(standRes.getIsEnabledValid())
                .setIsEnabledNotValid(standRes.getIsEnabledNotValid());

        PreviewRes res = AutoGen.build(globalGenConfig1)
                .fromDbGen(new DbGenSetting()
                        .setUrl(url)
                        .setUsername(username)
                        .setPassword(password)
                        .setTablePrefix(tablePrefix)
                        .setRemoveTablePrefix(removeTablePrefix)
                        .setGenEntity(isGenEntity)
                        .setGenMapperXml(isGenMapperXml)
                        .setGenMapper(isGenMapper)
                        .setGenDto(isGenDto)
                        .setGenService(isGenService)
                        .setGenServiceImpl(isGenServiceImpl)
                        .setGenController(isGenController)
                        .setGenControllerReq(isGenControllerReq)
                        .setGenMapStruct(isGenMapStruct)
                        .setExclude(exclude)
                )
                .auto(isPreview, true);
        return SRes.success(res);
    }

    private static SRes validateRequired(RequiredField... fields) {
        String missing = Arrays.stream(fields)
                .filter(field -> StrUtil.isBlank(field.value()))
                .map(RequiredField::name)
                .collect(Collectors.joining(","));
        return missing.isEmpty() ? null : SRes.error(missing + " is not null ");
    }

    private record RequiredField(String name, String value) {
    }

    /**
     * 生成代码
     */
    @UMapping(url = "/db/gen", method = MethodType.POST)
    public SRes gen(StandRes form) {
        return genOrPreview(form, false);
    }

    /**
     * 包扫描
     */
    @UMapping(url = "/db/scanPackage", method = MethodType.POST)
    public SRes scanPackage(@UParam String parentPackageName, @UParam String projectAbsolutePath,
                            @UParam String dtoPackageName, @UParam String entityPackageName,
                            @UParam String controllerPackageName) {
        PackageRes packageRes = new PackageRes();
        if (StrUtil.isBlank(parentPackageName)) parentPackageName = Easy4j.mainClassPath;
        String abPath = projectAbsolutePath + SP.SLASH + "src/main/java";
        if (StrUtil.isNotBlank(dtoPackageName)) {
            String dtoPackage = String.join(".", ListTs.asList(
                    parentPackageName,
                    dtoPackageName
            ));
            String filePath = abPath + SP.SLASH + (String.join(SP.SLASH, ListTs.asList(dtoPackage.split("\\."))));
            List<String> allDtos = new ArrayList<>();
            File file = new File(filePath);
            if (file.isDirectory()) {
                File[] files = file.listFiles();
                if (files == null) files = new File[]{};
                allDtos = Arrays.stream(files).filter(File::isFile).map(e -> e.getName().substring(0, e.getName().lastIndexOf(".") < 0 ? e.getName().length() : e.getName().lastIndexOf("."))).collect(Collectors.toList());
            }
            if (allDtos.isEmpty()) {
                try {
                    Set<Class<?>> classes = PackageScanner.scanPackage(dtoPackage, false);
                    allDtos = classes.stream().map(Class::getSimpleName).collect(Collectors.toList());
                    packageRes.setAllDtos(allDtos);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            } else {
                packageRes.setAllDtos(allDtos);
            }
        }
        if (StrUtil.isNotBlank(entityPackageName)) {
            String entityPackage = String.join(".", ListTs.asList(
                    parentPackageName,
                    entityPackageName
            ));
            String filePath = abPath + SP.SLASH + (String.join(SP.SLASH, ListTs.asList(entityPackage.split("\\."))));
            List<String> allEntitys = new ArrayList<>();
            File file = new File(filePath);
            if (file.isDirectory()) {
                File[] files = file.listFiles();
                if (files == null) files = new File[]{};
                allEntitys = Arrays.stream(files).filter(File::isFile).map(e -> e.getName().substring(0, e.getName().lastIndexOf(".") < 0 ? e.getName().length() : e.getName().lastIndexOf("."))).collect(Collectors.toList());
            }
            if (allEntitys.isEmpty()) {
                try {
                    Set<Class<?>> classes = PackageScanner.scanPackage(entityPackage, false);
                    allEntitys = classes.stream().map(Class::getSimpleName).collect(Collectors.toList());
                    packageRes.setAllEntitys(allEntitys);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            } else {
                packageRes.setAllEntitys(allEntitys);
            }

        }
        // 扫描controller文件
        if (StrUtil.isNotBlank(controllerPackageName)) {
            String packageName = String.join(".", ListTs.asList(
                    parentPackageName,
                    controllerPackageName
            ));
            String filePath = abPath + SP.SLASH + (String.join(SP.SLASH, ListTs.asList(packageName.split("\\."))));
            List<String> allEntitys = new ArrayList<>();
            File file = new File(filePath);
            if (file.isDirectory()) {
                File[] files = file.listFiles();
                if (files == null) files = new File[]{};
                allEntitys = Arrays.stream(files).filter(File::isFile).map(e -> e.getName().substring(0, e.getName().lastIndexOf(".") < 0 ? e.getName().length() : e.getName().lastIndexOf("."))).collect(Collectors.toList());
            }
            if (allEntitys.isEmpty()) {
                try {
                    Set<Class<?>> classes = PackageScanner.scanPackage(packageName, false);
                    allEntitys = classes.stream().map(Class::getSimpleName).collect(Collectors.toList());
                    packageRes.setAllControllers(allEntitys);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            } else {
                packageRes.setAllControllers(allEntitys);
            }

        }
        return SRes.success(packageRes);
    }


    /**
     * 自定义生成代码
     */
    @UMapping(url = "/custom/gen", method = MethodType.POST)
    public SRes customGen(CustomGenForm form) {
        SRes error = validateRequired(
                new RequiredField("domainName", form.getDomainName()),
                new RequiredField("cnDesc", form.getCnDesc()),
                new RequiredField("returnDtoName", form.getReturnDtoName()),
                new RequiredField("entityName", form.getEntityName()));
        if (error != null) {
            return error;
        }
        String domainName = form.getDomainName();
        String parentPackageName = form.getParentPackageName();
        String projectAbsolutePath = form.getProjectAbsolutePath();
        String urlPrefix = form.getUrlPrefix();
        boolean deleteIfExists = "true".equals(form.getDeleteIfExists());
        String cnDesc = form.getCnDesc();
        String returnDtoName = form.getReturnDtoName();
        String entityName = form.getEntityName();
        boolean isPreview = "true".equals(form.getIsPreview());
        String entityPackageName = form.getEntityPackageName();
        String controllerPackageName = form.getControllerPackageName();
        String controllerReqPackageName = form.getControllerReqPackageName();
        String dtoPackageName = form.getDtoPackageName();
        String mapperPackageName = form.getMapperPackageName();
        String mapperXmlPackageName = form.getMapperXmlPackageName();
        String serviceInterfacePackageName = form.getServiceInterfacePackageName();
        String serviceImplPackageName = form.getServiceImplPackageName();
        String createTimeName = StrUtil.toCamelCase(StrUtil.toUnderlineCase(form.getCreateTimeName()));
        String isDeletedName = StrUtil.toCamelCase(StrUtil.toUnderlineCase(form.getIsDeletedName()));
        String isEnabledName = StrUtil.toCamelCase(StrUtil.toUnderlineCase(form.getIsEnabledName()));
        String isDeletedValid = form.getIsDeletedValid();
        String isDeletedNotValid = form.getIsDeletedNotValid();
        String isEnabledValid = form.getIsEnabledValid();
        String isEnabledNotValid = form.getIsEnabledNotValid();
        String author = form.getAuthor();
        String headerDesc = form.getHeaderDesc();
        AutoGen build = AutoGen.build(MultiGenDto.build(
                        new GlobalGenConfig()
                                .setAuthor(author)
                                .setHeaderDesc(headerDesc)
                                .setParentPackageName(parentPackageName)
                                .setProjectAbsolutePath(projectAbsolutePath)
                                .setUrlPrefix(urlPrefix)
                                .setDeleteIfExists(deleteIfExists)
                                .setEntityPackageName(entityPackageName)
                                .setControllerPackageName(controllerPackageName)
                                .setControllerReqPackageName(controllerReqPackageName)
                                .setDtoPackageName(dtoPackageName)
                                .setMapperPackageName(mapperPackageName)
                                .setMapperXmlPackageName(mapperXmlPackageName)
                                .setServiceInterfacePackageName(serviceInterfacePackageName)
                                .setServiceImplPackageName(serviceImplPackageName)
                                .setCreateTimeName(createTimeName)
                                .setIsDeletedName(isDeletedName)
                                .setIsEnabledName(isEnabledName)
                                .setIsDeletedValid(isDeletedValid)
                                .setIsDeletedNotValid(isDeletedNotValid)
                                .setIsEnabledValid(isEnabledValid)
                                .setIsEnabledNotValid(isEnabledNotValid)
                )
                .multiGen(
                        domainName + "-" + returnDtoName + "-" + cnDesc + "-" + entityName
                ));
        boolean genMapper = "true".equals(form.getGenMapper());
        boolean isGenController = "true".equals(form.getGenController());
        boolean isGenControllerReq = "true".equals(form.getGenControllerReq());
        boolean isGenService = "true".equals(form.getGenService());
        boolean isGenServiceImpl = "true".equals(form.getGenServiceImpl());
        if (genMapper) build.genMapper(); // 外围的这几个是配合multiGen使用的
        if (isGenController) build.genController();
        if (isGenControllerReq) build.genControllerReq();
        if (isGenService) build.genIService();
        if (isGenServiceImpl) build.genServiceImpl();
        PreviewRes previewRes = new PreviewRes();
        if (!build.genList.isEmpty()) {
            previewRes = build.custom(isPreview, true);
        }
        return SRes.success(previewRes);
    }

    /**
     * 前端配置生成前的初始化 基于 arco-design-vue3组件库的arco-vue3-supertable
     */
    @UMapping(url = "/pageGenInit", method = MethodType.POST)
    public SRes pageGenInit(PageGenForm request) {
        PageViewRes pageViewRes = new PageViewRes();
        String parentPackageName = request.getParentPackageName();
        String controllerPackageName = request.getControllerPackageName();
        String projectAbsolutePath = request.getProjectAbsolutePath();
        if (StrUtil.isBlank(parentPackageName)) parentPackageName = Easy4j.mainClassPath;
        String dtoPackageName = request.getDtoPackageName();
        String entityPackageName = request.getEntityPackageName();
        String dtoName_ = request.getDtoName();
        String domainName_ = request.getDomainName();
        String dbUrl_ = request.getDbUrl();
        String controllerName = request.getControllerName();
        String isEnabledName = StrUtil.toCamelCase(StrUtil.toUnderlineCase(request.getIsEnabledName()));
        String isDeletedName = StrUtil.toCamelCase(StrUtil.toUnderlineCase(request.getIsDeletedName()));
        String isEnabledValid = request.getIsEnabledValid();
        String isEnabledNotValid = request.getIsEnabledNotValid();
        String isEnabledIsNumber = request.getIsEnabledIsNumber();
        SRes error = validateRequired(
                new RequiredField("dtoName", request.getDtoName()),
                new RequiredField("domainName", request.getDomainName()),
                new RequiredField("dbUrl", request.getDbUrl()),
                new RequiredField("controllerName", request.getControllerName()),
                new RequiredField("isEnabledName", request.getIsEnabledName()),
                new RequiredField("isDeletedName", request.getIsDeletedName()),
                new RequiredField("isEnabledValid", request.getIsEnabledValid()),
                new RequiredField("isEnabledNotValid", request.getIsEnabledNotValid()));
        if (error != null) {
            return error;
        }

        String abPath = projectAbsolutePath +
                File.separator +
                String.join(File.separator, ListTs.asList("src", "main", "java")) +
                File.separator +
                String.join(File.separator, parentPackageName.split("\\."));
        String dtoAb = abPath + File.separator + dtoPackageName;
        String domainAb = abPath + File.separator + entityPackageName;
        String dtoName = dtoAb + File.separator + dtoName_ + ".java";
        String domainName = domainAb + File.separator + domainName_ + ".java";
        try {
            File file = new File(dtoName);
            File file2 = new File(domainName);
            ClassParseResult dtoParse;
            ClassParseResult domainParse;
            if (file.exists() || file2.exists()) {
                if (file.exists()) {
                    dtoParse = JavaClassParser.INSTANCE.parse(dtoName);
                } else {
                    Class<?> dtoClass = Class.forName(parentPackageName + SP.DOT + dtoPackageName + SP.DOT + dtoName_);
                    dtoParse = clazzToClassParseResult(dtoClass);
                }
                if (file2.exists()) {
                    domainParse = JavaClassParser.INSTANCE.parse(domainName);
                } else {
                    Class<?> domainClass = Class.forName(parentPackageName + SP.DOT + entityPackageName + SP.DOT + domainName_);
                    domainParse = clazzToClassParseResult(domainClass);
                }
            } else {
                Class<?> dtoClass = Class.forName(parentPackageName + SP.DOT + dtoPackageName + SP.DOT + dtoName_);
                dtoParse = clazzToClassParseResult(dtoClass);
                Class<?> domainClass = Class.forName(parentPackageName + SP.DOT + entityPackageName + SP.DOT + domainName_);
                domainParse = clazzToClassParseResult(domainClass);
            }

            String tableName = domainParse.getTableName();

            Map<String, DatabaseColumnMetadata> columnNameMap = getDatabaseColumnMetadataMap(dbUrl_, tableName);

            pageViewRes.setUniqueId(RandomUtil.randomString(4) + "_" + StrUtil.blankToDefault(tableName, StrUtil.toUnderlineCase(domainParse.getClassName()).toLowerCase()));

            String schemaDesc = domainParse.getSchemaDesc();
            if (StrUtil.endWith(schemaDesc, "表")) schemaDesc = StrUtil.replaceLast(schemaDesc, "表", "");
            pageViewRes.setCnDesc(schemaDesc);
            pageViewRes.setRowKey(domainParse.getTableIdFieldName());
            pageViewRes.setControllerReqDtoName(StrUtil.lowerFirst(dtoName_) + "s");
            // scan all apis
            scanAllApi(abPath, parentPackageName, controllerPackageName, pageViewRes, controllerName);
            // default actions
            patchDefaultActions(pageViewRes);
            List<ClassField> fields = dtoParse.getFields();
            List<PageViewRes.ColumnInfo> objects = ListTs.mutableListOf();
            Class<AutoAudit> autoAuditClass = AutoAudit.class;
            List<String> auditFieldNames = Arrays.stream(ReflectUtil.getFields(autoAuditClass)).map(Field::getName).toList();
            int size = fields.size();
            for (int i = 0; i < size; i++) {
                ClassField field = fields.get(i);
                String fieldName = field.getFieldName();

                if (StrUtil.equals(isEnabledName, fieldName) && StrUtil.isNotBlank(fieldName)) {
                    pageViewRes.getActions()
                            .add(new PageViewRes.ACTION("enabled", "启用/禁用")
                                    .setType("confirm")
                                    .setConfirmMessage("确定要启用/禁用选中的数据吗？")
                            );
                }
                PageViewRes.ColumnInfo columnInfo = new PageViewRes.ColumnInfo();
                columnInfo.setTitle(StrUtil.blankToDefault(field.getCnDesc(), "-"));
                columnInfo.setDataIndex(fieldName);
                PageViewRes.ColumnInfo.Form form = columnInfo.getForm();
                // 不要删除字段
                if (StrUtil.equals(isDeletedName, fieldName)) {
                    continue;
                }
                // 审计字段不能出现在动态表单中
                if (auditFieldNames.contains(fieldName)) {
                    form.setCreatable(false);
                    form.setEditable(false);
                    // 这俩一般不在页面显示
                    if (ListTs.asList("createBy", "updateBy").contains(fieldName)) {
                        columnInfo.setVisible(false);
                    }
                }
                // 根据数据库字段信息来判断是否要必填
                String camelCase = StrUtil.toCamelCase(StrUtil.toUnderlineCase(fieldName).toLowerCase());
                DatabaseColumnMetadata databaseColumnMetadata = columnNameMap.get(camelCase);
                if (databaseColumnMetadata != null) {
                    int nullable = databaseColumnMetadata.getNullable();
                    if (nullable == 0 || "NO".equals(databaseColumnMetadata.getIsNullable())) {
                        form.setRequired(true);
                    }
                }
                String fieldType = field.getFieldType();
                boolean isDate = false;
                if (ListTs.asList("Date", "LocalDateTime", "LocalDate").contains(fieldType)) {
                    form.setType("date");
                    isDate = true;
                    form.setPlaceholder("请选择" + columnInfo.getTitle());
                } else if (ListTs.asList("String", "char", "Character").contains(fieldType)) {
                    form.setType("input");
                    form.setPlaceholder("请输入" + columnInfo.getTitle());
                } else if (ListTs.asList("int", "double", "short", "float", "BigDecimal", "Integer", "Double", "Short", "Float").contains(fieldType)) {
                    form.setType("number");
                    form.setPlaceholder("请输入" + columnInfo.getTitle());
                } else if (ListTs.asList("long", "Long").contains(fieldType)) {
                    // long类型单独处理 浏览器long类型会丢失精度 所以 这里直接转为text        l
                    form.setType("input");
                    form.setPlaceholder("请输入" + columnInfo.getTitle());
                } else if (ListTs.asList("boolean", "Boolean").contains(fieldType)) {
                    form.setType("switch");
                    form.setPlaceholder("请选择" + columnInfo.getTitle());
                } else {
                    form.setPlaceholder("请输入" + columnInfo.getTitle());
                }
                if (StrUtil.equals(isEnabledName, fieldName)) {
                    form.setType("switch");
                    Map<String, Object> attrs = form.getAttrs();
                    if (StrUtil.equals(isEnabledIsNumber, "true")) {
                        attrs.put("checked-value", Convert.toInt(isEnabledValid));
                        attrs.put("unchecked-value", Convert.toInt(isEnabledNotValid));
                    } else {
                        attrs.put("checked-value", isEnabledValid);
                        attrs.put("unchecked-value", isEnabledNotValid);
                    }
                }
                ClassField classField = ListTs.get(fields, i + 1);
                if (null != classField) {
                    form.setEnterNext(classField.getFieldName());
                }
                if (i < size - 1) {
                    if (isDate) {
                        columnInfo.setWidth(175);
                    } else {
                        columnInfo.setWidth(160);
                    }
                }
                objects.add(columnInfo);
            }
            pageViewRes.setColumns(objects);
        } catch (Exception e) {
            throw new RuntimeException("出现异常:" + e.getMessage());
        }
        return SRes.success(pageViewRes);
    }

    @Data
    public static class CustomGenForm {
        private String domainName;
        private String parentPackageName;
        private String projectAbsolutePath;
        private String urlPrefix;
        private String deleteIfExists;
        private String cnDesc;
        private String returnDtoName;
        private String entityName;
        private String isPreview;
        private String entityPackageName;
        private String controllerPackageName;
        private String controllerReqPackageName;
        private String dtoPackageName;
        private String mapperPackageName;
        private String mapperXmlPackageName;
        private String serviceInterfacePackageName;
        private String serviceImplPackageName;
        private String createTimeName;
        private String isDeletedName;
        private String isEnabledName;
        private String isDeletedValid;
        private String isDeletedNotValid;
        private String isEnabledValid;
        private String isEnabledNotValid;
        private String author;
        private String headerDesc;
        private String genMapper;
        private String genController;
        private String genControllerReq;
        private String genService;
        private String genServiceImpl;
    }

    @Data
    public static class PageGenForm {
        private String parentPackageName;
        private String controllerPackageName;
        private String projectAbsolutePath;
        private String dtoPackageName;
        private String entityPackageName;
        private String dtoName;
        private String domainName;
        private String dbUrl;
        private String controllerName;
        private String isEnabledName;
        private String isDeletedName;
        private String isEnabledValid;
        private String isEnabledNotValid;
        private String isEnabledIsNumber;
    }

    /**
     * 使用临时连接读取目标表列信息，读取结束即关闭连接。
     *
     * @param dbUrl 数据库连接简写，密码允许包含分隔符
     * @param tableName 目标表名
     * @return 按驼峰字段名索引的列元数据
     * @throws SQLException 无法读取或关闭数据库连接
     */
    private static Map<String, DatabaseColumnMetadata> getDatabaseColumnMetadataMap(
            String dbUrl, String tableName) throws SQLException {
        ConnectionString connection = ConnectionString.parse(dbUrl);
        TempDataSource tempDataSource = new TempDataSource(connection);
        Map<String, DatabaseColumnMetadata> columnNameMap = new HashMap<>();
        try (Connection quietConnection = tempDataSource.getQuietConnection()) {
            Dialect dialect = DialectFactory.get(quietConnection);
            List<DatabaseColumnMetadata> columnsNoCacheQuiet = dialect.getColumnsNoCacheQuiet(quietConnection.getCatalog(), quietConnection.getSchema(), tableName);
            columnNameMap = ListTs.toMap(columnsNoCacheQuiet, e -> StrUtil.toCamelCase(StrUtil.toUnderlineCase(e.getColumnName()).toLowerCase()));
        }
        return columnNameMap;
    }

    private ClassParseResult clazzToClassParseResult(Class<?> dtoClass) {
        ClassParseResult classParseResult = new ClassParseResult();
        classParseResult.setClassName(dtoClass.getName());
        classParseResult.setTableName(Optional.ofNullable(dtoClass.getAnnotation(TableName.class)).map(TableName::value).orElseGet(() -> StrUtil.toUnderlineCase(dtoClass.getSimpleName())));
        classParseResult.setSchemaDesc(Optional.ofNullable(dtoClass.getAnnotation(Schema.class)).map(Schema::description).orElse(dtoClass.getSimpleName()));
        Field[] fields = ReflectUtil.getFields(dtoClass);
        List<ClassField> collect = Arrays.stream(fields).map(field -> {
            int modifiers = field.getModifiers();
            if (Modifier.isFinal(modifiers) || Modifier.isStatic(modifiers) || Modifier.isTransient(modifiers)) {
                return null;
            }
            if (field.isAnnotationPresent(TableId.class)) {
                String tableIdFieldName = classParseResult.getTableIdFieldName();
                if (StrUtil.isBlank(tableIdFieldName)) classParseResult.setTableIdFieldName(field.getName());
            }
            ClassField classField = new ClassField();
            classField.setFieldName(field.getName());
            classField.setFieldType(field.getType().getSimpleName());
            classField.setCnDesc(Optional.ofNullable(field.getAnnotation(Schema.class)).map(Schema::description).orElseGet(field::getName));
            return classField;
        }).filter(Objects::nonNull).collect(Collectors.toList());
        classParseResult.setFields(collect);
        return classParseResult;
    }

    private void patchDefaultActions(PageViewRes pageViewRes) {
        List<PageViewRes.ACTION> actions = pageViewRes.getActions();
        actions.add(new PageViewRes.ACTION("view", "查看")
                .setMessage("查看成功"));
        actions.add(new PageViewRes.ACTION("edit", "编辑")
                .setMessage("编辑成功"));
        actions.add(new PageViewRes.ACTION("delete", "删除")
                .setStatus("danger")
                .setType("confirm")
                .setConfirmMessage("确定要删除选中的数据吗？")
                .setMessage("删除成功")
        );
    }

    private static void scanAllApi(String abPath, String parentPackageName, String controllerPackageName, PageViewRes pageViewRes, String controllerName) {
        Set<PageViewRes.API> allUrls = new HashSet<>();
        if (StrUtil.isNotBlank(controllerPackageName)) {
            String filePath = abPath + File.separator + controllerPackageName;
            List<String> allEntitys = new ArrayList<>();
            File file = new File(filePath);
            if (file.exists() && file.isDirectory()) {
                File[] files = file.listFiles();
                if (files == null) files = new File[]{};
                allEntitys = Arrays.stream(files)
                        .filter(File::isFile)
                        .map(e -> e.getName().substring(0, e.getName().lastIndexOf(".") < 0 ? e.getName().length() : e.getName().lastIndexOf(".")))
                        .collect(Collectors.toList());
                for (String allEntity : allEntitys) {
                    if (!StrUtil.equals(controllerName, allEntity)) continue;
                    // ast parse
                    List<ClassApi> classApis = JavaClassParser.INSTANCE.parseApi(abPath + File.separator + controllerPackageName + File.separator + allEntity + ".java");
                    for (ClassApi classApi : classApis) {
                        String url = classApi.getUrl();
                        PageViewRes.API api = new PageViewRes.API();
                        api.setUrl(url);
                        api.setSummary(classApi.getSummary());
                        api.setDescription(classApi.getDescription());
                        allUrls.add(api);
                    }
                }
            }
            // jar 环境
            if (allEntitys.isEmpty()) {
                String cp = String.join(".", ListTs.asList(
                        parentPackageName,
                        controllerPackageName
                ));
                try {
                    Set<Class<?>> classes = PackageScanner.scanPackage(cp, false);
                    for (Class<?> aClass : classes) {
                        String simpleName = aClass.getSimpleName();
                        if (!StrUtil.equals(controllerName, simpleName)) continue;
                        if (!(aClass.isAnnotationPresent(Controller.class) || aClass.isAnnotationPresent(RestController.class))) {
                            continue;
                        }
                        if (aClass.isAnnotationPresent(RequestMapping.class)) {
                            RequestMapping annotation = aClass.getAnnotation(RequestMapping.class);
                            String[] value = annotation.value();
                            String[] path = annotation.path();
                            String[] strings = ArrayUtil.addAll(value, path);
                            String prefix = ListTs.get(strings, 0);
                            Method[] methods = ReflectUtil.getMethods(aClass);
                            for (Method method : methods) {
                                List<Class<? extends Annotation>> list = ListTs.asList(RequestMapping.class, PostMapping.class, GetMapping.class, PutMapping.class, DeleteMapping.class);
                                if (list.stream().noneMatch(method::isAnnotationPresent)) {
                                    continue;
                                }
                                boolean annotationPresent = method.isAnnotationPresent(Operation.class);
                                String summary_ = "";
                                String description_ = "";
                                if (annotationPresent) {
                                    Operation annotation1 = method.getAnnotation(Operation.class);
                                    summary_ = annotation1.summary();
                                    description_ = annotation1.description();
                                }
                                final String summary = summary_;
                                final String description = description_;
                                list.stream().filter(method::isAnnotationPresent).findFirst().ifPresent(e -> {
                                    Annotation annotation1 = method.getAnnotation(e);
                                    Map<String, Object> annotationAttributes = AnnotationUtils.getAnnotationAttributes(annotation1);
                                    String[] path2 = (String[]) annotationAttributes.get("path");
                                    String[] value2 = (String[]) annotationAttributes.get("value");
                                    String url = ListTs.get(ArrayUtil.addAll(value2, path2), 0);
                                    String allUrl = StrUtil.removeSuffix(
                                            StrUtil.addPrefixIfNot(
                                                    StrUtil.removeSuffix(
                                                            prefix,
                                                            "/"
                                                    )
                                                    , "/"
                                            ),
                                            "/"
                                    ) + "/" + StrUtil.removePrefix(url, "/");
                                    // 处理 /{id} 这种 如果 /{id}/xxx 这种可能会被误操作 但是先不管
                                    allUrl = ListTs.asList(allUrl.split("/")).stream().map(e2 -> {
                                        if (StrUtil.isWrap(e2, "{", "}")) {
                                            return null;
                                        }
                                        return e2;
                                    }).filter(Objects::nonNull).collect(Collectors.joining("/"));
                                    PageViewRes.API api = new PageViewRes.API();
                                    api.setUrl(allUrl);
                                    api.setSummary(summary);
                                    api.setDescription(description);
                                    allUrls.add(api);
                                });
                            }
                        }
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }

        }
        String rL = StrUtil.replaceLast(controllerName, "Controller", "");
        for (PageViewRes.API allUrl : allUrls) {
            String url = allUrl.getUrl();
            if (StrUtil.contains(url, "pageQuery" + rL)) {
                if (StrUtil.isBlank(pageViewRes.getPageApiUrl())) pageViewRes.setPageApiUrl(url);
            }
            if (StrUtil.contains(url, "save" + rL)) {
                if (StrUtil.isBlank(pageViewRes.getFormAddApiUrl())) pageViewRes.setFormAddApiUrl(url);
            }
            if (StrUtil.contains(url, "delete" + rL)) {
                if (StrUtil.isBlank(pageViewRes.getFormDeleteApiUrl())) pageViewRes.setFormDeleteApiUrl(url);
            }
            if (StrUtil.contains(url, "update" + rL)) {
                if (StrUtil.isBlank(pageViewRes.getFormUpdateApiUrl())) pageViewRes.setFormUpdateApiUrl(url);
            }
            if (StrUtil.contains(url, "enableOrDisable" + rL)) {
                if (StrUtil.isBlank(pageViewRes.getEnableOrDisabledUrl())) pageViewRes.setEnableOrDisabledUrl(url);
            }
        }
        List<PageViewRes.API> strings = new ArrayList<>(allUrls);
        strings.sort(Comparator.comparing(PageViewRes.API::getUrl));
        pageViewRes.setAllApiUrl(strings);
    }

}
