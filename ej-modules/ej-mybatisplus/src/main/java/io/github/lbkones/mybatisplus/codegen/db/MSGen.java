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
package io.github.lbkones.mybatisplus.codegen.db;

import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.collection.ArrayUtil;
import io.github.lbkones.pure.text.StrUtil;
import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseProblemException;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.printer.lexicalpreservation.LexicalPreservingPrinter;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.context.api.gen.JavaBaseMethod;
import io.github.lbkones.mybatisplus.codegen.GlobalGenConfig;
import io.github.lbkones.mybatisplus.codegen.servlet.PreviewRes;
import lombok.Data;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.*;
import java.nio.file.Files;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * MapperStruct Gen
 */
public class MSGen {

    private final GlobalGenConfig globalGenConfig;

    private final DbGenSetting dbGenSetting;

    private final List<EntityInfo> entityInfos;

    public MSGen(GlobalGenConfig globalGenConfig, DbGenSetting dbGenSetting_, List<EntityInfo> entityInfos_) {
        this.globalGenConfig = globalGenConfig;

        this.dbGenSetting = dbGenSetting_;
        this.entityInfos = entityInfos_;
    }

    public Map<String, Object> getParams(PreviewRes.PInfo EntityPInfo) throws Exception {
        boolean genDto = dbGenSetting.isGenDto();
        boolean genEntity = dbGenSetting.isGenEntity();

        List<JavaBaseMethod> methods = ListTs.newArrayList();
        Set<String> importList = new LinkedHashSet<>();
        importList.add("io.github.lbkones.mapstruct.TransferMapper");
        importList.add("org.mapstruct.Mapper");
        importList.add("org.mapstruct.factory.Mappers");
        String parentPackageName = globalGenConfig.getParentPackageName();
        List<ClassInfo> allClassInfo = new ArrayList<>();
        File file = getPackageDirectory(globalGenConfig.getEntityPackageName());
        if (file.exists() && file.isDirectory()) {
            File[] files = file.listFiles();
            if (files != null) {
                for (File file1 : files) {
                    if (file1.isDirectory()) {
                        continue;
                    }
                    ClassInfo classInfo = new ClassInfo();
                    String name = file1.getName();
                    int i = name.lastIndexOf(".");
                    if (i > 0) {
                        String subName = name.substring(0, i);
                        classInfo.setName(parentPackageName + "." + globalGenConfig.getEntityPackageName() + "." + subName);
                        classInfo.setSimpleName(subName);
                        allClassInfo.add(classInfo);
                    }

                }
            }
        }
        // fix bug
        if (EntityPInfo != null) {
            List<PreviewRes.PItem> itemList = EntityPInfo.getItemList();
            for (PreviewRes.PItem pItem : itemList) {
                String fileName = pItem.getFileName();
                int i = fileName.indexOf(".");
                if (i > 0) {
                    fileName = fileName.substring(0, i);
                }
                ClassInfo classInfo = new ClassInfo();
                classInfo.setSimpleName(fileName);
                classInfo.setName(parentPackageName + "." + globalGenConfig.getEntityPackageName() + "." + fileName);
                if (!allClassInfo.contains(classInfo)) {
                    allClassInfo.add(classInfo);
                }
            }
        }

        for (ClassInfo clazz : allClassInfo) {
            String currentClassName = clazz.getSimpleName();
            if (entityInfos != null) {
                if (entityInfos.stream().noneMatch(e -> StrUtil.equals(e.getSchema(), currentClassName))) {
                    continue;
                }
            }
            ClassInfo[] value = new ClassInfo[0];
            if (genDto) {
                String s = currentClassName + "Dto";
                ClassInfo classInfo = new ClassInfo();
                classInfo.setSimpleName(s);
                classInfo.setName(parentPackageName + "." + globalGenConfig.getDtoPackageName() + "." + s);
                value = ArrayUtil.append(value, classInfo);
            }
            if (genEntity) {
                value = ArrayUtil.append(value, clazz);
            }
            importList.add(clazz.getName());
            for (ClassInfo toClass : value) {
                if (null == toClass) continue;
                importList.add(toClass.getName());

                String simpleName = toClass.getSimpleName();

                JavaBaseMethod javaBaseMethod = new JavaBaseMethod();
                javaBaseMethod.setReturnTypeName(simpleName);
                javaBaseMethod.setMethodName("to" + StrUtil.upperFirst(simpleName));
                javaBaseMethod.setParams(currentClassName + " " + StrUtil.lowerFirst(currentClassName));

                if (!methods.contains(javaBaseMethod)) {
                    methods.add(javaBaseMethod);
                }

                // flip
                JavaBaseMethod javaBaseMethod2 = new JavaBaseMethod();
                javaBaseMethod2.setReturnTypeName(currentClassName);
                javaBaseMethod2.setMethodName("to" + StrUtil.upperFirst(currentClassName));
                javaBaseMethod2.setParams(simpleName + " " + StrUtil.lowerFirst(simpleName));
                if (!methods.contains(javaBaseMethod2)) {
                    methods.add(javaBaseMethod2);
                }
            }
        }
        File mapperFile = getMapperFile();
        boolean mapperExists = mapperFile.exists();
        if (!mapperExists && ListTs.isEmpty(methods)) {
            return null;
        }
        Map<String, Object> params = MapUtil.newHashMap();
        if (mapperExists) {
            params.put("existingSource", mergeMapper(mapperFile, importList, methods));
        }
        params.put("parentPackageName", globalGenConfig.getParentPackageName());
        params.put("mapperStructPackageName", globalGenConfig.getMapperStructPackageName());
        params.put("importList", importList);
        params.put("mapperStructClassSimpleName", globalGenConfig.getMapperStructClassSimpleName());
        params.put("methodList", methods);
        return params;
    }

    File getMapperFile() {
        return new File(getPackageDirectory(globalGenConfig.getMapperStructPackageName()),
                globalGenConfig.getMapperStructClassSimpleName() + ".java");
    }

    private File getPackageDirectory(String packageName) {
        String parentPath = globalGenConfig.getParentPackageName().replace('.', File.separatorChar);
        String packagePath = packageName.replace('.', File.separatorChar);
        return new File(String.join(File.separator, globalGenConfig.getProjectAbsolutePath(),
                "src", "main", "java", parentPath, packagePath));
    }

    private String mergeMapper(File file, Set<String> generatedImports, List<JavaBaseMethod> methods) throws IOException {
        String source = Files.readString(file.toPath());
        JavaParser parser = new JavaParser(new ParserConfiguration()
                .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_17));
        ParseResult<CompilationUnit> result = parser.parse(source);
        if (!result.isSuccessful()) {
            throw new IllegalArgumentException("无法解析 MapStruct 源文件 " + file,
                    new ParseProblemException(result.getProblems()));
        }
        CompilationUnit unit = result.getResult().get();
        String mapperName = globalGenConfig.getMapperStructClassSimpleName();
        ClassOrInterfaceDeclaration mapper = unit.getInterfaceByName(mapperName)
                .orElseThrow(() -> new IllegalArgumentException("未在 " + file + " 中找到接口 " + mapperName));
        Map<String, String> existingImports = new HashMap<>();
        unit.getImports().stream().filter(imp -> !imp.isAsterisk())
                .forEach(imp -> existingImports.put(imp.getName().getIdentifier(), imp.getNameAsString()));
        Map<String, String> generatedTypes = new HashMap<>();
        generatedImports.forEach(name -> generatedTypes.put(getLastDotName(name), name));

        LexicalPreservingPrinter.setup(unit);
        boolean changed = false;
        for (JavaBaseMethod method : methods) {
            MethodDeclaration declaration = StaticJavaParser.parseMethodDeclaration(
                    method.getReturnTypeName() + " " + method.getMethodName() + "(" + method.getParams() + ");");
            String parameterName = declaration.getParameter(0).getType().asString();
            String qualifiedParameter = generatedTypes.get(parameterName);
            boolean exists = mapper.getMethodsByName(method.getMethodName()).stream()
                    .filter(existing -> existing.getParameters().size() == 1)
                    .map(existing -> existing.getSignature().getParameterTypes().get(0).asString())
                    .anyMatch(type -> qualifiedParameter.equals(type) || (parameterName.equals(type)
                            && qualifiedParameter.equals(existingImports.getOrDefault(type, qualifiedParameter))));
            if (!exists) {
                declaration.getParameter(0).setType(addImport(unit, existingImports, parameterName, qualifiedParameter));
                String returnType = method.getReturnTypeName();
                declaration.setType(addImport(unit, existingImports, returnType, generatedTypes.get(returnType)));
                mapper.addMember(declaration);
                changed = true;
            }
        }
        return changed ? LexicalPreservingPrinter.print(unit) : source;
    }

    private String addImport(CompilationUnit unit, Map<String, String> existingImports, String simpleName, String qualifiedName) {
        String existing = existingImports.putIfAbsent(simpleName, qualifiedName);
        if (existing == null) {
            unit.addImport(qualifiedName);
        }
        return existing == null || existing.equals(qualifiedName) ? simpleName : qualifiedName;
    }

    private final static Pattern pattern = Pattern.compile("^[a-zA-Z_$][a-zA-Z0-9_$]*(?:\\.[a-zA-Z_$][a-zA-Z0-9_$]*)*$");

    protected String getTypeName(Type type, Set<String> fieldImportList) {
        if (type instanceof ParameterizedType) {
            ParameterizedType parameterizedType = (ParameterizedType) type;
            // 获取原始类型，如 List
            Type rawType = parameterizedType.getRawType();
            // 获取泛型类型参数
            Type[] actualTypeArguments = parameterizedType.getActualTypeArguments();
            StringBuilder sb = new StringBuilder();
            String typeName1 = rawType.getTypeName();
            String lastDotName = getLastDotName(typeName1);
            checkIsNeedImport(typeName1, fieldImportList);
            sb.append(lastDotName);
            sb.append("<");
            for (int i = 0; i < actualTypeArguments.length; i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                Type actualTypeArgument = actualTypeArguments[i];
                checkIsNeedImport(actualTypeArgument.getTypeName(), fieldImportList);
                String typeName = getTypeName(actualTypeArgument, fieldImportList);
                // 递归处理泛型参数
                sb.append(getLastDotName(typeName));
            }
            sb.append(">");
            return sb.toString();
        } else if (type instanceof GenericArrayType) {
            GenericArrayType arrayType = (GenericArrayType) type;
            // 递归处理数组元素的类型
            String componentTypeName = getTypeName(arrayType.getGenericComponentType(), fieldImportList);
            return componentTypeName + "[]";
        } else {
            String typeName = type.getTypeName();
            checkIsNeedImport(typeName, fieldImportList);
            return getLastDotName(typeName);
        }
    }

    protected void checkIsNeedImport(String name, Set<String> fieldImportList) {
        boolean contains = ListTs.asList("int", "byte", "short", "long", "boolean", "float", "double", "char").contains(name);

        if (!StrUtil.startWith(name, "java.lang") && !contains) {

            Matcher matcher = pattern.matcher(name);
            if (matcher.matches()) {
                fieldImportList.add(name);
            }
        }
    }

    public static String getLastDotName(String name) {
        List<String> list = ListTs.asList(name.split("\\."));
        if (list.size() > 1) {
            return list.get(list.size() - 1);
        } else {
            return name;
        }
    }


    @Data
    public static class ClassInfo {
        private String name;
        private String simpleName;

        @Override
        public boolean equals(Object object) {
            if (this == object) return true;
            if (object == null || getClass() != object.getClass()) return false;
            ClassInfo classInfo = (ClassInfo) object;
            return Objects.equals(name, classInfo.name) && Objects.equals(simpleName, classInfo.simpleName);
        }

        @Override
        public int hashCode() {
            return Objects.hash(name, simpleName);
        }
    }
}

