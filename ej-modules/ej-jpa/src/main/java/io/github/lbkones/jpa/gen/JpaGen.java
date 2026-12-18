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
package io.github.lbkones.jpa.gen;

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.core.Desc;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.context.api.gen.AbstractCodeGen;
import io.github.lbkones.knife4j.ControllerModule;
import io.github.lbkones.jpa.gen.domain.GenField;
import io.github.lbkones.jpa.Comment;
import io.github.lbkones.jpa.base.BaseDto;
import io.github.lbkones.jpa.base.BaseService;
import io.github.lbkones.jpa.gen.annotations.GenDomainName;
import io.github.lbkones.jpa.gen.domain.*;
import freemarker.cache.ClassTemplateLoader;
import freemarker.template.Configuration;
import freemarker.template.Template;
import freemarker.template.TemplateException;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.github.lbkones.pure.text.SP;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.io.StringWriter;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 从 JPA 实体生成服务、DTO 和控制器，读入审计基类的继承字段。
 * 生成时使用当前配置的目标目录，已有文件保留。
 *
 * @author likunkun
 * @create 2018-06-06 15:07
 */
@Desc("与 jpa 和 easy4j 深度耦合 根据 jpa entity 生成 service、ServiceImpl、dto、Cotnroller 代码 生成完成之后可以进行简单的增删改查")
public class JpaGen extends AbstractCodeGen<ConfigJpaGen> {

    /**
     * 创建待绑定配置的生成器，由工厂方法完成初始化。
     */
    private JpaGen() {
    }

    /**
     * 绑定本次任务的配置，调用 gen 时才写入文件。
     *
     * @param configJpaGen 工程生成配置
     * @return 持有该配置的独立生成器
     */
    public static JpaGen build(ConfigJpaGen configJpaGen) {
        JpaGen jpaGen = new JpaGen();
        jpaGen.setConfigGen(configJpaGen);
        return jpaGen;
    }

    /**
     * 扫描指定实体包，使用 UTF-8 读取模板并生成缺失的源码，保留已经存在的文件。
     *
     * @throws Exception 扫描实体包、加载类或读写模板失败
     */
    @Override
    protected void genTemplate() throws Exception {
        ConfigJpaGen configJpaGen = this.getConfigGen();
        String baseUrl = configJpaGen.getJavaBaseUrl();
        String workPath = configJpaGen.getMainClassPackage();
        String classPathTmpl = configJpaGen.getTmplClassPath();
        String scanpackage = StrUtil.blankToDefault(configJpaGen.getScanPackageName(), "domain");
        Configuration cfg = new Configuration(Configuration.VERSION_2_3_31);
        cfg.setTemplateLoader(new ClassTemplateLoader(JpaGen.class, SP.SLASH + classPathTmpl));
        cfg.setDefaultEncoding(StandardCharsets.UTF_8.name());
        String domainBasePackage = workPath + "." + scanpackage;
        String interfacePackageName = workPath + ".service";
        String interfaceImplPackageName = workPath + ".service.impl";
        String daoPackageName = workPath + ".dao";
        String dtoPackageName = workPath + ".dto";
        String controllerPackageName = workPath + ".controller";
        List<Class<?>> classes = scanClasses(domainBasePackage);

        if (ListTs.isEmpty(classes)) {
            throw new EasyException(domainBasePackage + "下没有找到需要生成的Entity实体");
        }

        String javaBaseUrl = baseUrl + File.separator + "java";
        genInterface(cfg, configJpaGen, classes, javaBaseUrl, interfacePackageName);
        genImpl(cfg, configJpaGen, classes, javaBaseUrl, interfaceImplPackageName);
        genDao(cfg, configJpaGen, classes, javaBaseUrl, daoPackageName);
        genDto(cfg, configJpaGen, classes, javaBaseUrl, dtoPackageName);
        genController(cfg, configJpaGen, classes, javaBaseUrl, controllerPackageName, workPath);

    }

    /**
     * 为实体生成控制器，输出路径按目标包名确定。
     *
     * @param cfg 使用工程模板的 FreeMarker 配置
     * @param configJpaGen 当前生成配置
     * @param classes 扫描得到的实体类型
     * @param javaBaseUrl Java 源码根目录
     * @param controllerPackageName 控制器包名
     * @param workPath 应用根包名，用于导入服务和 DTO
     * @throws IOException 无法读取模板或写入源码
     * @throws TemplateException 模板渲染失败
     */
    private void genController(Configuration cfg, ConfigJpaGen configJpaGen, List<Class<?>> classes,
                                      String javaBaseUrl, String controllerPackageName, String workPath)
            throws IOException, TemplateException {
        Template template3 = cfg.getTemplate("controller.ftl");
        for (Class<?> aClass : classes) {
            String p = aClass.getName();
            String simpleName = aClass.getSimpleName();
            GenJpaController genInterface = new GenJpaController();
            genInterface.setBaseUrl(javaBaseUrl);
            genInterface.setPackageName(controllerPackageName);
            String s = StrUtil.lowerFirst(simpleName);
            genInterface.setFirstLowDomainName(s);
            genInterface.setDomainName(simpleName);
            GenDomainName annotation = aClass.getAnnotation(GenDomainName.class);
            String aValue = null;
            List<String> importList = ListTs.newArrayList();
            if (null != annotation) {
                aValue = annotation.value();
            }
            List<String> objects = ListTs.newArrayList();
            if (StrUtil.isBlank(aValue)) {
                aValue = simpleName;
            }
            importList.add(Tag.class.getName());
            objects.add(Tag.class.getSimpleName() + "(name=\"" + aValue + "\")");
            if (configJpaGen.getGroupControllerModule()) {
                objects.add(ControllerModule.class.getSimpleName() + "(name=\"" + s + "\",description=\"" + aValue + "\")");
                importList.add(ControllerModule.class.getName());
            }
            genInterface.setAnnotationList(objects);
            genInterface.setGenDomainName(aValue);
            genInterface.setControllerName(simpleName + "Controller");

            importList.add(workPath + SP.DOT + "dto" + SP.DOT + simpleName + "Dto");
            importList.add(workPath + SP.DOT + "service" + SP.DOT + "I" + simpleName + "Service");
            genInterface.setImportList(importList);

            if (configJpaGen.getGenNote()) {
                genInterface.setLineList(
                        ListTs.asList(
                                "/**",
                                " * by easy4j-gen auto generate",
                                " */"
                        ));
            }

            writeSource(template3, genInterface, javaBaseUrl, controllerPackageName, genInterface.getControllerName());
        }
    }

    /**
     * 为实体生成服务接口，输出路径按目标包名确定。
     *
     * @param cfg 使用工程模板的 FreeMarker 配置
     * @param configJpaGen 当前生成配置
     * @param classes 扫描得到的实体类型
     * @param javaBaseUrl Java 源码根目录
     * @param interfacePackageName 服务接口包名
     * @throws IOException 无法读取模板或写入源码
     * @throws TemplateException 模板渲染失败
     */
    private void genInterface(Configuration cfg, ConfigJpaGen configJpaGen, List<Class<?>> classes,
                                     String javaBaseUrl, String interfacePackageName)
            throws IOException, TemplateException {
        String workPath = configJpaGen.getMainClassPackage();
        Template template = cfg.getTemplate("iservice.ftl");
        for (Class<?> aClass : classes) {
            String p = aClass.getName();
            String simpleName = aClass.getSimpleName();
            GenInterface genInterface = new GenInterface();
            genInterface.setBaseUrl(javaBaseUrl);
            genInterface.setPackageName(interfacePackageName);
            genInterface.setInterfaceName("I" + simpleName + "Service");
            genInterface.setDomainName(simpleName);
            genInterface.setFirstLowDomainName(StrUtil.lowerFirst(simpleName));

            List<String> importList = ListTs.newArrayList();
            importList.add(workPath + SP.DOT + "dto" + SP.DOT + simpleName + "Dto");
            genInterface.setImportList(importList);

            if (configJpaGen.getGenNote()) {
                genInterface.setLineList(
                        ListTs.asList(
                                "/**",
                                " * by easy4j-gen auto generate",
                                " */"
                        ));
            }

            writeSource(template, genInterface, javaBaseUrl, interfacePackageName, genInterface.getInterfaceName());
        }
    }

    /**
     * 为实体生成服务实现，输出路径按目标包名确定。
     *
     * @param cfg 使用工程模板的 FreeMarker 配置
     * @param configJpaGen 当前生成配置
     * @param classes 扫描得到的实体类型
     * @param javaBaseUrl Java 源码根目录
     * @param interfaceImplPackageName 服务实现包名
     * @throws IOException 无法读取模板或写入源码
     * @throws TemplateException 模板渲染失败
     */
    private void genImpl(Configuration cfg, ConfigJpaGen configJpaGen, List<Class<?>> classes,
                                String javaBaseUrl, String interfaceImplPackageName)
            throws IOException, TemplateException {
        String workPath = configJpaGen.getMainClassPackage();
        Template template2 = cfg.getTemplate("iserviceimpl.ftl");
        for (Class<?> aClass : classes) {
            String p = aClass.getName();
            String simpleName = aClass.getSimpleName();
            GenInterfaceImpl genInterface = new GenInterfaceImpl();
            genInterface.setBaseUrl(javaBaseUrl);
            genInterface.setPackageName(interfaceImplPackageName);
            genInterface.setInterfaceName("I" + simpleName + "Service");
            genInterface.setInterfaceImplName("I" + simpleName + "ServiceImpl");
            genInterface.setDomainName(simpleName);
            genInterface.setFirstLowDomainName(StrUtil.lowerFirst(simpleName));

            if (configJpaGen.getGenNote()) {
                genInterface.setLineList(
                        ListTs.asList(
                                "/**",
                                " * by easy4j-gen auto generate",
                                " */"
                        ));
            }

            List<String> annotationList = ListTs.newArrayList();
            annotationList.add(Service.class.getSimpleName());
            genInterface.setAnnotationList(annotationList);

            List<String> importList = ListTs.newArrayList();
            importList.add(Service.class.getName());
            importList.add(BaseService.class.getName());

            importList.add(workPath + SP.DOT + "dto" + SP.DOT + simpleName + "Dto");
            importList.add(workPath + SP.DOT + "service" + SP.DOT + "I" + simpleName + "Service");
            importList.add(aClass.getName());
            importList.add(workPath + SP.DOT + "dao" + SP.DOT + simpleName + "Dao");

            genInterface.setImportList(importList);
            writeSource(template2, genInterface, javaBaseUrl, interfaceImplPackageName, genInterface.getInterfaceImplName());
        }
    }

    /**
     * 为实体生成仓库接口，输出路径按目标包名确定。
     *
     * @param cfg 使用工程模板的 FreeMarker 配置
     * @param configJpaGen 当前生成配置
     * @param classes 扫描得到的实体类型
     * @param javaBaseUrl Java 源码根目录
     * @param daoPackageName 仓库接口包名
     * @throws IOException 无法读取模板或写入源码
     * @throws TemplateException 模板渲染失败
     */
    private void genDao(Configuration cfg, ConfigJpaGen configJpaGen, List<Class<?>> classes,
                               String javaBaseUrl, String daoPackageName)
            throws IOException, TemplateException {
        Template template3 = cfg.getTemplate("dao.ftl");
        for (Class<?> aClass : classes) {
            String p = aClass.getName();
            String simpleName = aClass.getSimpleName();
            GenJpaDao genInterface = new GenJpaDao();
            genInterface.setBaseUrl(javaBaseUrl);
            genInterface.setPackageName(daoPackageName);
            genInterface.setDaoClassName(simpleName + "Dao");
            genInterface.setDomainName(simpleName);

            List<String> importList = ListTs.newArrayList();
            importList.add(Repository.class.getName());
            importList.add(aClass.getName());
            importList.add(JpaRepository.class.getName());
            importList.add(JpaSpecificationExecutor.class.getName());

            List<String> annotationList = ListTs.newArrayList();
            annotationList.add(Repository.class.getSimpleName());
            genInterface.setAnnotationList(annotationList);

            genInterface.setImportList(importList);

            if (configJpaGen.getGenNote()) {
                genInterface.setLineList(
                        ListTs.asList(
                                "/**",
                                " * by easy4j-gen auto generate",
                                " */"
                        ));
            }

            writeSource(template3, genInterface, javaBaseUrl, daoPackageName, genInterface.getDaoClassName());
        }
    }

    /**
     * 为实体生成数据传输对象，输出路径按目标包名确定。
     *
     * @param cfg 使用工程模板的 FreeMarker 配置
     * @param configJpaGen 当前生成配置
     * @param classes 扫描得到的实体类型
     * @param javaBaseUrl Java 源码根目录
     * @param dtoPackageName 数据传输对象包名
     * @throws IOException 无法读取模板或写入源码
     * @throws TemplateException 模板渲染失败
     */
    private void genDto(Configuration cfg, ConfigJpaGen configJpaGen, List<Class<?>> classes,
                               String javaBaseUrl, String dtoPackageName)
            throws IOException, TemplateException {
        Template template4 = cfg.getTemplate("dto.ftl");
        List<String> collect = Arrays.stream(ReflectUtil.getFields(BaseDto.class)).map(Field::getName).distinct().collect(Collectors.toList());
        for (Class<?> aClass : classes) {
            Field[] fields = ReflectUtil.getFields(aClass);
            Set<String> fieldImportList = new HashSet<>();
            List<GenField> fieldList = ListTs.newArrayList();
            for (Field field : fields) {
                int modifiers = field.getModifiers();
                if (Modifier.isStatic(modifiers)) {
                    continue;
                }
                String name1 = field.getName();
                if (collect.contains(name1)) {
                    continue;
                }
                GenField genField = new GenField();
                genField.setName(name1);
                Class<?> type = field.getType();

                // 处理泛型对象
                Type genericType = field.getGenericType();
                if (genericType instanceof ParameterizedType || genericType instanceof GenericArrayType) {
                    String typeName = getTypeName(genericType, fieldImportList);
                    genField.setType(typeName);
                } else {
                    checkIsNeedImport(type.getTypeName(), fieldImportList);
                    String simpleName = getSimpleName(configJpaGen, type);
                    genField.setType(simpleName);
                }

                Comment annotation = field.getAnnotation(Comment.class);
                if (Objects.nonNull(annotation)) {
                    String value = annotation.value();
                    genField.setFieldLine(ListTs.asList(
                            "// " + value,
                            "@Schema(description = \"" + value + "\")"
                    ));
                }
                fieldList.add(genField);
            }
            fieldImportList.add(Schema.class.getName());
            String p = aClass.getName();
            String simpleName = aClass.getSimpleName();
            String simpnameDto = simpleName + "Dto";
            List<String> annotationList = ListTs.newArrayList();
            GenDto genInterface = new GenDto();
            GenDomainName annotation = aClass.getAnnotation(GenDomainName.class);
            String aValue = null;
            if (null != annotation) {
                aValue = annotation.value();
            }
            if (StrUtil.isBlank(aValue)) {
                aValue = simpleName;
            }
            annotationList.add(Schema.class.getSimpleName() + "(description=\"" + aValue + "\",name=\"" + simpnameDto + "\")");
            genInterface.setGenDomainName(aValue);

            genInterface.setBaseUrl(javaBaseUrl);
            genInterface.setPackageName(dtoPackageName);
            genInterface.setDtoClassName(simpnameDto);
            genInterface.setFieldList(fieldList);
            if (configJpaGen.getGenNote()) {
                genInterface.setLineList(
                        ListTs.asList(
                                "/**",
                                " * by easy4j-gen auto generate",
                                " */"
                        ));
            }

            fieldImportList.add(BaseDto.class.getName());
            fieldImportList.add(Data.class.getName());
            fieldImportList.add(EasyException.class.getName());
            fieldImportList.add(EqualsAndHashCode.class.getName());
            genInterface.setImportList(
                    ListTs.newArrayList(fieldImportList.iterator())
            );
            annotationList.add(Data.class.getSimpleName());
            annotationList.add(EqualsAndHashCode.class.getSimpleName() + "(callSuper = true)");
            genInterface.setAnnotationList(annotationList);

            writeSource(template4, genInterface, javaBaseUrl, dtoPackageName, genInterface.getDtoClassName());
        }
    }

    /**
     * 渲染完成后以 UTF-8 创建源码文件。生成器与用户编辑同一目标时保留已经存在的版本。
     *
     * @param template 待渲染的模板
     * @param model 模板数据
     * @param root Java 源码根目录
     * @param packageName 生成类型所在包
     * @param typeName 不含扩展名的类型名
     * @throws IOException 创建目录或写文件失败
     * @throws TemplateException 模板渲染失败
     */
    private void writeSource(Template template, Object model, String root, String packageName, String typeName)
            throws IOException, TemplateException {
        Path target = Path.of(combineUrlAndPackageName(root, packageName), typeName + ".java");
        if (Files.isRegularFile(target)) {
            return;
        }
        /*
         * 先在内存中渲染，避免模板异常留下半份源码。创建文件时再次原子检查，
         * 另一任务在渲染期间先写入时不覆盖它。
         */
        StringWriter source = new StringWriter();
        template.process(model, source);
        Files.createDirectories(target.getParent());
        try {
            Files.writeString(target, source.toString(), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        } catch (FileAlreadyExistsException occupied) {
            if (!Files.isRegularFile(target)) {
                throw occupied;
            }
        }
    }

    /**
     * 计算 DTO 字段类型。日期转字符串开关也适用于审计基类的本地时间。
     *
     * @param configJpaGen 当前生成配置，日期转字符串默认开启
     * @param typeClass 实体字段的非空 Java 类型
     * @return 生成的 DTO 字段简单类型名
     */
    public String getSimpleName(ConfigJpaGen configJpaGen, Class<?> typeClass) {
        String simpleName = typeClass.getSimpleName();
        if (Boolean.TRUE.equals(configJpaGen.getGenDtoDateToString())
                && (typeClass == LocalDateTime.class || "Date".equals(simpleName))) {
            return "String";
        }
        return simpleName;
    }

}
