package io.github.lbkones.initializr;

import io.github.lbkones.pure.collection.ListTs;

import javax.lang.model.SourceVersion;
import java.util.List;

/**
 * 仅接收项目元数据和选择标识。请求不能指定模板路径、依赖坐标或任意配置值。
 *
 * @param starter 单个 Starter 构件名
 * @param template 该 Starter 下的模板标识
 * @param group Maven 组织标识
 * @param artifact 工程名，同时用作压缩包根目录
 * @param version 业务项目版本
 * @param packageName Java 根包
 * @param port 应用端口，范围为 1 至 65535
 * @param format 配置文件扩展名，支持 properties 和 yaml
 * @param modules 额外模块标识，未选时传空列表
 * @param features 最终启用的功能，未选时传空列表
 */
record ProjectRequest(String starter, String template, String group, String artifact, String version,
                      String packageName, int port, String format, List<String> modules, List<String> features) {

    /**
     * 对所有将写入路径、源码、文件名和 XML 的值使用白名单。
     * 限制目录层数和保留设备名，保证压缩包也可在 Windows 解压。
     *
     * @param catalog 服务端已加载的目录
     * @return 已确认模板及选项归属的 Starter
     * @throws IllegalArgumentException 元数据不合法或选择与目录不符
     */
    ProjectCatalog.Starter validate(ProjectCatalog catalog) {
        var entry = catalog.starters.get(starter);
        if (entry == null || !entry.templates.containsKey(template)) {
            throw new IllegalArgumentException("请选择一个有效的 Starter 及其配套模板");
        }
        if (artifact == null || !artifact.matches("[a-z][a-z0-9-]{0,62}") || reserved(artifact)) {
            throw new IllegalArgumentException("项目名请使用小写字母开头的字母、数字和短横线，最多 63 位");
        }
        if (group == null || group.length() > 100 || !group.matches("[A-Za-z][A-Za-z0-9_-]*(\\.[A-Za-z0-9_-]+)*")) {
            throw new IllegalArgumentException("请填写有效的 Maven Group ID");
        }
        if (version == null || !version.matches("[0-9][A-Za-z0-9_.-]{0,39}")) {
            throw new IllegalArgumentException("项目版本需以数字开头，最多 40 位");
        }
        if (packageName == null || packageName.length() > 100
                || !packageName.matches("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*){0,11}")) {
            throw new IllegalArgumentException("包名各段需以小写字母开头，使用小写字母、数字和下划线");
        }
        for (String part : packageName.split("\\.")) {
            if (reserved(part) || SourceVersion.isKeyword(part, SourceVersion.RELEASE_17) || part.equals("java")) {
                throw new IllegalArgumentException("包名包含 Java 关键字或保留名称");
            }
        }
        if (port < 1 || port > 65535 || !("properties".equals(format) || "yaml".equals(format))) {
            throw new IllegalArgumentException("请检查服务端口和配置格式");
        }
        /*
         * 旧目录允许显式勾选 ej-rpc。兼容已打开页面提交的原选项，前提是该 Starter
         * 已经通过 ej-schedule 引入 RPC。生成器仍只从当前目录中的附加模块构建 POM。
         */
        var allowedModules = ListTs.newArrayList(entry.modules);
        if (entry.includes.contains("ej-rpc")) {
            allowedModules.add("ej-rpc");
        }
        if (modules == null || features == null || modules.size() > allowedModules.size()
                || features.size() > entry.features.size()
                || modules.stream().anyMatch(java.util.Objects::isNull)
                || features.stream().anyMatch(java.util.Objects::isNull)
                || !allowedModules.containsAll(modules)
                || !entry.features.containsAll(features)) {
            throw new IllegalArgumentException("所选模块或功能与 Starter 不兼容");
        }
        return entry;
    }

    /**
     * 检查已经限制为小写的单个目录名。
     *
     * @param name 无路径分隔符的名称
     * @return 是否为 Windows 设备名
     */
    private static boolean reserved(String name) {
        return name.matches("con|prn|aux|nul|com[1-9]|lpt[1-9]");
    }
}
