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
package io.github.lbkones.common.header;

import io.github.lbkones.pure.core.ExceptionUtil;
import io.github.lbkones.pure.text.StrUtil;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.github.lbkones.common.exception.EasyException;
import io.github.lbkones.common.i18n.I18nUtils;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.common.utils.EasyMap;
import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.system.SysConstant;
import io.swagger.v3.oas.annotations.media.Schema;

import java.io.Serial;
import java.io.Serializable;
import java.util.Locale;

/**
 * 统一响应中的业务码、消息与数据，使用映射结构保留应用自定义的字段名称。
 * 默认文档示例遵循 MVC 的长整数序列化规则。
 *
 * @param <T> 响应携带的业务数据类型
 * @author bokun.li
 */
@Schema(
        description = "通用信息返回实体",
        name = "EasyResult",
        example = """
                {
                  "code": "0",
                  "message": "操作成功",
                  "data": null,
                  "errorInfo": null,
                  "traceId": "",
                  "cost": "250"
                }
                """
)
public class EasyResult<T> extends EasyMap<String, Object> implements Serializable {

    /**
     * 这些参数名称，可以全局更改一次
     */
    @Schema(hidden = true)
    private static String CODE = "code";

    @Schema(hidden = true)
    private static String MESSAGE = "message";

    @Schema(hidden = true)
    private static String DATA = "data";

    @Schema(hidden = true)
    private static String RPC_METHOD = "rpcMethod";

    @Schema(hidden = true)
    private static String ERROR_INFO = "errorInfo";

    @Schema(hidden = true)
    private static String TRACE_ID = "traceId";


    @Schema(hidden = true)
    private static String COST = "cost";

    @Serial
    private static final long serialVersionUID = 6095433538316185020L;


    public static void setCODE(String CODE_) {
        EasyResult.CODE = CODE_;
    }

    public static void setMESSAGE(String MESSAGE_) {
        EasyResult.MESSAGE = MESSAGE_;
    }

    public static void setDATA(String DATA_) {
        EasyResult.DATA = DATA_;
    }

    public static void setRPC_METHOD(String RPC_METHOD_) {
        EasyResult.RPC_METHOD = RPC_METHOD_;
    }

    public static void setERROR_INFO(String ERROR_INFO_) {
        EasyResult.ERROR_INFO = ERROR_INFO_;
    }

    public static void setTRACE_ID(String TRACE_ID_) {
        EasyResult.TRACE_ID = TRACE_ID_;
    }

    public static void setCOST(String COST_) {
        EasyResult.COST = COST_;
    }


    public EasyResult() {
        this.setCode(String.valueOf(SysConstant.SUCCESS_CODE))
                .setMessage(I18nUtils.getOperateSuccessStr())
                .setData(null);
    }

    public EasyResult(String code, String message, T data) {
        this.setCode(code)
                .setMessage(message)
                .setData(data);
    }

    public EasyResult(String code) {
        this.setCode(code);
    }


    public EasyResult(String code, String message) {
        this.setCode(code)
                .setMessage(message);
    }

    /**
     * 获取业务状态码
     *
     * @return 业务状态码（0=成功，非0=错误）
     */
    @Schema(
            description = "业务状态码（0=成功，非0=错误）",
            example = "0",
            requiredMode = Schema.RequiredMode.REQUIRED
    )
    public String getCode() {
        Object obj = get(CODE);
        return obj != null ? obj.toString() : null;
    }

    /**
     * 设置业务状态码
     */
    public EasyResult<T> setCode(String code) {
        this.put(CODE, code);
        return this;
    }

    /**
     * 获取耗时时间
     *
     * @return 业务状态码（0=成功，非0=错误）
     */
    @Schema(
            description = "耗时时间",
            example = "0",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED
    )
    public Long getCost() {
        Object obj = get(COST);
        return obj != null ? Long.parseLong(obj.toString()) : null;
    }

    /**
     * 设置耗时时间
     */
    public EasyResult<T> setCost(Long cost) {
        this.put(COST, cost);
        return this;
    }

    /**
     * 获取业务状态码
     *
     * @return 业务状态码（0=成功，非0=错误）
     */
    @Schema(
            description = "链路ID",
            example = "xxxx",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED
    )
    public String getTraceId() {
        Object obj = get(CODE);
        return obj != null ? obj.toString() : null;
    }

    /**
     * 设置业务状态码
     */
    public EasyResult<T> setTraceId(String traceId) {
        this.put(TRACE_ID, traceId);
        return this;
    }

    /**
     * 获取远程调用方法（内部字段，不在 API 文档中显示）
     */
    @Schema(hidden = true)
    public String getRpcMethod() {
        Object obj = get(RPC_METHOD);
        return obj != null ? obj.toString() : null;
    }

    /**
     * 设置远程调用方法
     */
    public EasyResult<T> setRpcMethod(String rpcMethod) {
        this.put(RPC_METHOD, rpcMethod);
        return this;
    }

    /**
     * 获取提示消息
     *
     * @return 提示消息内容
     */
    @Schema(
            description = "提示消息",
            example = "操作成功",
            requiredMode = Schema.RequiredMode.REQUIRED
    )
    public String getMessage() {
        Object obj = get(MESSAGE);
        return obj != null ? obj.toString() : null;
    }

    /**
     * 设置提示消息
     */
    public EasyResult<T> setMessage(String message) {
        this.put(MESSAGE, message);
        return this;
    }

    /**
     * 获取错误堆栈信息
     *
     * @return 错误详细信息
     */
    @Schema(
            description = "错误堆栈信息",
            example = "java.lang.NullPointerException: ...",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED,
            nullable = true
    )
    public String getErrorInfo() {
        Object obj = get(ERROR_INFO);
        return obj != null ? obj.toString() : null;
    }

    /**
     * 设置错误堆栈信息
     */
    public EasyResult<T> setErrorInfo(String errorInfo) {
        this.put(ERROR_INFO, errorInfo);
        return this;
    }

    /**
     * 获取返回对象
     *
     * @return 业务数据对象
     */
    @Schema(
            description = "返回对象/业务数据",
            example = "null",
            requiredMode = Schema.RequiredMode.NOT_REQUIRED,
            nullable = true
    )
    public T getData() {
        Object o = get(DATA);
        if (o != null) {
            return (T) o;
        }
        return null;
    }

    /**
     * 设置返回对象
     */
    public EasyResult<T> setData(T data) {
        this.put(DATA, data);
        return this;
    }

    /**
     * 默认code取1
     *
     * @param data 要返回的参数
     * @param <T>  约束泛型
     * @return EasyResult<T>
     */
    public static <T> EasyResult<T> ok(T data) {
        EasyResult<T> easyResult = new EasyResult<T>();
        easyResult.setData(data);
        return easyResult;
    }

    /**
     * 默认code取1
     *
     * @param data 要返回的参数
     * @param <T>  约束泛型
     * @return EasyResult<T>
     */
    public static <T> EasyResult<T> ok(T data, String message) {
        return new EasyResult<T>().setData(data).setMessage(message);
    }


    /**
     * 将code强制改为200
     *
     * @param data 要返回的值
     * @param <T>  泛型约束
     * @return EasyResult
     */
    public static <T> EasyResult<T> ok200(T data) {
        return new EasyResult<T>().setCode("200").setData(data);
    }

    public static <T> EasyResult<T> okCode(String code) {
        EasyResult<T> easyResult = new EasyResult<T>();
        easyResult.setCode(code);
        String message1 = I18nUtils.getMessage(code);
        if (StrUtil.isNotBlank(message1)) {
            easyResult.setMessage(message1);
        } else {
            easyResult.setMessage(I18nUtils.getOperateSuccessStr());
        }
        return easyResult;
    }

    public static <T> EasyResult<T> okCode(String code, T data) {
        EasyResult<T> easyResult = new EasyResult<T>();
        easyResult.setData(data);
        easyResult.setCode(code);
        String message1 = I18nUtils.getMessage(code);
        if (StrUtil.isNotBlank(message1)) {
            easyResult.setMessage(message1);
        } else {
            easyResult.setMessage(I18nUtils.getOperateSuccessStr());
        }
        return easyResult;
    }

    public static <T> EasyResult<T> okCode(String code, String message, T data) {
        EasyResult<T> easyResult = new EasyResult<T>()
                .setData(data)
                .setMessage(message)
                .setCode(code);
        String message1 = I18nUtils.getMessage(code);
        if (StrUtil.isNotBlank(message1)) {
            easyResult.setMessage(message1);
        } else {
            easyResult.setMessage(I18nUtils.getOperateSuccessStr());
        }
        return easyResult;
    }


    @JsonIgnore
    public static <T> EasyResult<T> error(String message) {
        EasyResult<T> easyResult = new EasyResult<T>();
        easyResult.setCode(BusCode.A00003);
        easyResult.setMessage(message);
        return easyResult;
    }

    public static <T> EasyResult<T> parseI18nWithData(String i18nCode, T data) {

        EasyResult<T> easyResult = new EasyResult<T>();
        easyResult.setCode(i18nCode);
        easyResult.setMessage(I18nUtils.getMessage(i18nCode));
        easyResult.setData(data);
        return easyResult;
    }

    public static <T> EasyResult<T> parseFromI18n(String i18nCode, String... args) {

        EasyResult<T> easyResult = new EasyResult<T>();
        easyResult.setCode(i18nCode);
        easyResult.setMessage(I18nUtils.getMessage(i18nCode, args));
        return easyResult;
    }


    // 失败返回（code ≠ 0）
    public static <T> EasyResult<T> error(String code, String message) {
        return new EasyResult<T>().setCode(code)
                .setMessage(message);
    }

    // 失败返回（带异常信息）
    public static <T> EasyResult<T> error(String code, String message, String errorInfo) {
        EasyResult<T> result = new EasyResult<>();
        result.setCode(code)
                .setMessage(message)
                .setErrorInfo(errorInfo);
        return result;
    }

    @JsonIgnore
    public static <T> EasyResult<T> error(Throwable e) {
        EasyResult<T> easyResult = new EasyResult<T>();
        easyResult.setCode(BusCode.A00003);
        easyResult.setMessage(I18nUtils.getOperateErrorStr());
        if (!(e instanceof EasyException)) {
            easyResult.setErrorInfo(ExceptionUtil.getStackTraceInfo(e));
        }
        return easyResult;
    }

    @JsonIgnore
    public static <T> EasyResult<T> errorGateway(Throwable e) {
        EasyResult<T> easyResult = new EasyResult<T>();
        easyResult.setCode(BusCode.A00061);
        easyResult.setMessage(e.getMessage());
        if (!(e instanceof EasyException)) {
            easyResult.setErrorInfo(ExceptionUtil.getStackTraceInfo(e));
        }
        return easyResult;
    }

    /**
     * 使用当前线程语言解析业务异常，消息格式为错误码后接逗号分隔的参数。
     *
     * @param e 要转换的异常
     * @param <T> 结果中的业务数据类型
     * @return 解析后的失败结果，非业务异常会附带堆栈，仅供内部使用
     */
    public static <T> EasyResult<T> toI18n(Throwable e) {
        return toI18n(e, null);
    }

    /**
     * 用指定语言解析业务异常。已注册的消息保留业务码，历史纯文本异常保留原文并使用系统错误码。
     *
     * @param e 要转换的异常，业务异常可使用 EasyException.wrap 传递参数
     * @param locale 目标语言，传 null 时使用当前线程语言
     * @param <T> 结果中的业务数据类型
     * @return 解析后的失败结果，非业务异常附带内部堆栈，不能直接作为公开接口响应
     */
    public static <T> EasyResult<T> toI18n(Throwable e, Locale locale) {
        if (e instanceof EasyException && StrUtil.isNotEmpty(e.getMessage())) {
            String message = e.getMessage();
            int separator = message.indexOf(SP.COMMA);
            String key = separator > 0 ? message.substring(0, separator) : message;
            /*
             * 旧调用允许仅传错误码或在错误码末尾保留逗号。
             * 无参数也要使用显式语言，避免异步调用误用执行线程的语言。
             */
            String[] args = separator > 0
                    ? StrUtil.splitLiteral(message.substring(separator + 1), SP.COMMA)
                    : SP.EMPTY_ARRAY;
            String translated = I18nUtils.getMessage(key, locale, args);
            return StrUtil.isEmpty(translated) ? error(message) : error(key, translated);
        }

        EasyResult<T> result = error(I18nUtils.getMessage(BusCode.A00003, locale));
        if (!(e instanceof EasyException)) {
            result.setErrorInfo(ExceptionUtil.getStackTraceInfo(e));
        }
        return result;
    }


    @JsonIgnore
    public boolean isSuccess() {
        return String.valueOf(SysConstant.SUCCESS_CODE).equals(this.getCode());
    }


    @Override
    public String toString() {
        return JacksonUtil.toJsonContainNull(this);
    }

    /**
     * 兼容获取消息和错误
     *
     * @author bokun.li
     * @date 2025-06-15
     */
    @JsonIgnore
    public String getMsgAndError() {
        String message1 = StrUtil.blankToDefault(this.getMessage(), "");
        String error1 = StrUtil.blankToDefault(this.getErrorInfo(), "");
        return StrUtil.blankToDefault(message1, "") + (StrUtil.isNotBlank(error1) ? ":" + error1 : "");
    }
}
