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
package io.github.lbkones.pure.system;

import io.github.lbkones.pure.text.SP;

import java.io.File;
import java.io.IOException;
import java.net.JarURLConnection;
import java.net.URL;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * 在类加载器可见的目录或 JAR 文件中查找包下的顶层类。
 * 每次扫描独立去重并关闭自行打开的 JAR，类加载操作不会初始化类。
 */
public class PackageScanner {

    /**
     * 创建扫描工具，可直接调用静态方法。
     */
    public PackageScanner() {
    }

    /**
     * 递归扫描指定包及子包，加载扫描到的顶层类。
     *
     * @param packageName 非空包名，例如 com.example.demo
     * @return 按扫描顺序去重的类集合，没有匹配项时返回空集合
     * @throws Exception 无法访问资源或无法加载某个匹配类时抛出
     */
    public static Set<Class<?>> scanPackage(String packageName) throws Exception {
        return scanPackage(packageName, true);
    }

    /**
     * 扫描指定包并按需要包含子包，在同一个类加载器中加载匹配的顶层类。
     *
     * @param packageName 非空包名
     * @param recursive   是否包含子包
     * @return 按扫描顺序去重的类集合，没有匹配项时返回空集合
     * @throws Exception 无法访问资源或无法加载某个匹配类时抛出
     */
    public static Set<Class<?>> scanPackage(String packageName, boolean recursive) throws Exception {
        ClassLoader loader = resolveClassLoader();
        Set<Class<?>> classes = new LinkedHashSet<>();
        for (String className : scanClassNames(packageName, recursive, loader)) {
            classes.add(loader.loadClass(className));
        }
        return classes;
    }

    /**
     * 只扫描类名，适用于需要筛选名称而不需加载类的场景。
     *
     * @param packageName 非空包名
     * @param recursive   是否包含子包
     * @return 按扫描顺序去重的全限定类名，没有匹配项时返回空集合
     * @throws Exception 无法读取包资源时抛出
     */
    public static Set<String> scanPackageForClassName(String packageName, boolean recursive) throws Exception {
        return scanClassNames(packageName, recursive, resolveClassLoader());
    }

    /**
     * 取得本次扫描使用的类加载器，优先沿用调用线程的上下文加载器。
     *
     * @return 用于发现资源和加载类的类加载器
     */
    private static ClassLoader resolveClassLoader() {
        ClassLoader contextLoader = Thread.currentThread().getContextClassLoader();
        return contextLoader == null ? PackageScanner.class.getClassLoader() : contextLoader;
    }

    /**
     * 按资源所在位置收集类名，仅处理目录和标准 JAR 包资源。
     *
     * @param packageName 非空包名
     * @param recursive   是否包含子包
     * @param loader      用于发现包资源的类加载器
     * @return 按扫描顺序去重的顶层类名
     * @throws Exception 无法读取资源或目录地址无法转换为本地路径时抛出
     */
    private static Set<String> scanClassNames(String packageName, boolean recursive, ClassLoader loader)
            throws Exception {
        String packagePath = packageName.replace('.', '/');
        Set<String> classNames = new LinkedHashSet<>();
        Enumeration<URL> resources = loader.getResources(packagePath);
        while (resources.hasMoreElements()) {
            URL resource = resources.nextElement();
            if ("file".equals(resource.getProtocol())) {
                scanDirectory(packageName, new File(resource.toURI()), recursive, classNames);
            } else if ("jar".equals(resource.getProtocol())) {
                scanJar(resource, packagePath + "/", recursive, classNames);
            }
        }
        return classNames;
    }

    /**
     * 收集目录中的顶层类，根据配置进入子目录。
     *
     * @param packageName 与当前目录对应的包名
     * @param directory   待扫描目录，不可列举时跳过
     * @param recursive   是否包含子包
     * @param classNames  用于追加类名的结果集合
     */
    private static void scanDirectory(
            String packageName, File directory, boolean recursive, Set<String> classNames) {
        File[] files = directory.listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            String fileName = file.getName();
            if (file.isDirectory()) {
                if (recursive) {
                    scanDirectory(packageName + "." + fileName, file, true, classNames);
                }
            } else if (file.isFile() && isTopLevelClass(fileName)) {
                classNames.add(packageName + "." + fileName.substring(0, fileName.length() - SP.DOT_CLASS.length()));
            }
        }
    }

    /**
     * 收集 JAR 中属于目标包的类名，每次独立打开并关闭 JAR 文件。
     *
     * @param resource      指向 JAR 中包资源的地址
     * @param packagePrefix 以斜杠结尾的包路径，用于区分前缀相同的其他包
     * @param recursive     是否包含子包
     * @param classNames    用于追加类名的结果集合
     * @throws IOException 无法打开或读取 JAR 文件时抛出
     */
    private static void scanJar(URL resource, String packagePrefix, boolean recursive, Set<String> classNames)
            throws IOException {
        JarURLConnection connection = (JarURLConnection) resource.openConnection();
        /*
         * 禁用连接缓存，使当前扫描可关闭自己打开的 JAR 而不影响同一加载器的其他访问。
         */
        connection.setUseCaches(false);
        try (JarFile jarFile = connection.getJarFile()) {
            Enumeration<JarEntry> entries = jarFile.entries();
            while (entries.hasMoreElements()) {
                String entryName = entries.nextElement().getName();
                if (!entryName.startsWith(packagePrefix) || !isTopLevelClass(entryName)) {
                    continue;
                }
                if (recursive || entryName.indexOf('/', packagePrefix.length()) < 0) {
                    String className = entryName.substring(0, entryName.length() - SP.DOT_CLASS.length());
                    classNames.add(className.replace('/', '.'));
                }
            }
        }
    }

    /**
     * 判断条目是否为顶层类文件，沿用按美元符号排除内部类的规则。
     *
     * @param name 文件名或 JAR 条目名
     * @return 是顶层类文件时返回 true
     */
    private static boolean isTopLevelClass(String name) {
        return name.endsWith(SP.DOT_CLASS) && name.indexOf('$') < 0;
    }

    /**
     * 演示如何扫描当前工具包中的类型及类名。
     *
     * @param args 命令行参数，演示不使用该参数
     * @throws Exception 无法扫描或加载类时抛出
     */
    public static void main(String[] args) throws Exception {
        String packageName = PackageScanner.class.getPackageName();
        System.out.println("===== 扫描到的类（Class对象） =====");
        for (Class<?> type : scanPackage(packageName, false)) {
            System.out.println(type.getSimpleName());
        }
        System.out.println("\n===== 扫描到的类名（仅当前包） =====");
        for (String className : scanPackageForClassName(packageName, false)) {
            System.out.println(className);
        }
    }
}
