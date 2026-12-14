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
package easy4j.infra.common.utils;


import easy4j.infra.common.annotations.Desc;

/**
 * A00001=操作成功
 * A00002=操作失败
 * A00003=系统错误
 * A00004=参数{0}不能为空
 * A00005=HTTP请求参数异常,{0}
 * A00006=不支持当前请求的媒体类型
 * A00007=该接口不支持当前 HTTP 方法
 */
public class BusCode {

    @Desc("操作成功")
    public static final String A00001 = "A00001";
    @Desc("操作失败")
    public static final String A00002 = "A00002";
    @Desc("系统错误")
    public static final String A00003 = "A00003";
    @Desc("系统错误 {0}")
    public static final String A000031 = "A000031";
    @Desc("参数{0}不能为空")
    public static final String A00004 = "A00004";
    @Desc("HTTP请求参数异常,{0}")
    public static final String A00005 = "A00005";
    @Desc("不支持当前请求的媒体类型")
    public static final String A00006 = "A00006";
    @Desc("该接口不支持当前 HTTP 方法")
    public static final String A00007 = "A00007";
    @Desc("数据已变更请刷新后再次提交")
    public static final String A00008 = "A00008";
    @Desc("没有可以更新的记录")
    public static final String A00009 = "A00009";
    @Desc("禁用成功")
    public static final String A00010 = "A00010";
    @Desc("启用成功")
    public static final String A00011 = "A00011";
    @Desc("要操作的记录不存在,或者已经被删除")
    public static final String A00012 = "A00012";
    @Desc("要查询的记录不存在")
    public static final String A00013 = "A00013";
    @Desc("dto没有@Id注解")
    public static final String A00014 = "A00014";
    @Desc("主键为空")
    public static final String A00015 = "A00015";
    @Desc("dto没有Version注解")
    public static final String A00016 = "A00016";
    @Desc("版本号version为空")
    public static final String A00017 = "A00017";
    @Desc("版本号version非数字")
    public static final String A00018 = "A00018";
    @Desc("删除失败")
    public static final String A00019 = "A00019";
    @Desc("未找到要删除的数据")
    public static final String A00020 = "A00020";
    @Desc("不能重复请求")
    public static final String A00021 = "A00021";

    @Desc("请求过于频繁，请稍后重试")
    public static final String A00022 = "A00022";

    @Desc("服务暂时不可用，已触发熔断")
    public static final String A00023 = "A00023";

    @Desc("服务暂时不可用，已被降级")
    public static final String A00024 = "A00024";

    @Desc("热点参数请求过于频繁")
    public static final String A00025 = "A00025";

    @Desc("系统负载过高，暂时无法处理请求")
    public static final String A00026 = "A00026";

    @Desc("没有访问权限")
    public static final String A00027 = "A00027";

    @Desc("请求被拒绝")
    public static final String A00028 = "A00028";

    @Desc("缺少请求头{0}")
    public static final String A00029 = "A00029";

    @Desc("请使用POST方式提交")
    public static final String A00030 = "A00030";

    @Desc("用户名不能为空")
    public static final String A00031 = "A00031";
    @Desc("密码不能为空")
    public static final String A00032 = "A00032";

    @Desc("认证失败")
    public static final String A00033 = "A00033";

    @Desc("鉴权失败，非法token")
    public static final String A00034 = "A00034";

    @Desc("用户未登录或会话过期")
    public static final String A00035 = "A00035";

    @Desc("用户检查未通过")
    public static final String A00036 = "A00036";

    @Desc("用户不存在")
    public static final String A00037 = "A00037";

    @Desc("SQL条件不能为空")
    public static final String A00038 = "A00038";

    @Desc("该资源【{0}】已经被锁定，备注：{1}")
    public static final String A00039 = "A00039";

    @Desc("JSON不合法")
    public static final String A00040 = "A00040";

    @Desc("暂时不支持这个功能")
    public static final String A00041 = "A00041";

    @Desc("资源{0}锁定失败，有其他人正在操作")
    public static final String A00042 = "A00042";

    @Desc("缺少加密随机数")
    public static final String A00043 = "A00043";

    @Desc("已登录过不能再次登录")
    public static final String A00044 = "A00044";

    @Desc("远程调用异常,{0}")
    public static final String A00045 = "A00045";

    @Desc("{0}查询{1}结果为空")
    public static final String A00046 = "A00046";

    @Desc("不支持的类型:{0}")
    public static final String A00047 = "A00047";

    @Desc("写入失败:{0}")
    public static final String A00048 = "A00048";

    @Desc("更新失败:{0}")
    public static final String A00049 = "A00049";

    @Desc("删除失败:{0}")
    public static final String A00050 = "A00050";

    @Desc("您没有访问该资源{0}的权限")
    public static final String A00051 = "A00051";

    @Desc("用户已过期")
    public static final String A00052 = "A00052";

    @Desc("用户已锁定")
    public static final String A00053 = "A00053";

    @Desc("密钥已过期")
    public static final String A00054 = "A00054";

    @Desc("用户未启用")
    public static final String A00055 = "A00055";

    @Desc("【检查失败】-此参数【{0}】为必填项；它不能为空")
    public static final String A00056 = "A00056";

    @Desc("时间格式错误{0}")
    public static final String A00057 = "A00057";

    @Desc("危险语句{0}")
    public static final String A00058 = "A00058";

    @Desc("{0}字段不存在{1}")
    public static final String A00059 = "A00059";

    @Desc("{0}不存在")
    public static final String A00060 = "A00060";

    @Desc("网关异常:{0}")
    public static final String A00061 = "A00061";

    @Desc("未传入自定义认证实现")
    public static final String A00062 = "A00062";

    @Desc("username不能为空")
    public static final String A00063 = "A00063";

    @Desc("bearerToken不能为空")
    public static final String A00064 = "A00064";

    @Desc("违反唯一性约束{0}")
    public static final String A00065 = "A00065";

    @Desc("验证码不能为空")
    public static final String A00066 = "A00066";

    @Desc("请求体缺失或格式不正确")
    public static final String A00067 = "A00067";

    @Desc("参数{0}格式不正确")
    public static final String A00068 = "A00068";

    @Desc("参数校验失败")
    public static final String A00069 = "A00069";

    @Desc("请求的资源不存在")
    public static final String A00070 = "A00070";

    @Desc("上传内容超过大小限制")
    public static final String A00071 = "A00071";

}
