package io.github.lbkones.webmvc;

import io.github.lbkones.pure.core.Desc;
import io.github.lbkones.common.i18n.I18nUtils;
import io.github.lbkones.pure.core.BusCode;
import io.github.lbkones.pure.bean.ReflectUtil;
import io.github.lbkones.pure.core.ExceptionList;
import io.github.lbkones.pure.text.SP;
import io.github.lbkones.pure.text.StrUtil;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.MethodParameter;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

import java.lang.reflect.Field;
import java.util.Locale;

/**
 * 将 MVC 对象绑定、方法参数及 Jakarta 约束错误转换为公开提示。
 * 每次调用独立收集消息，不保存请求对象和被拒绝的值，也不负责写入日志。
 */
final class MvcValidationMessages {

    /**
     * 仅提供当前模块使用的校验消息转换，无需创建实例。
     */
    private MvcValidationMessages() {
    }

    /**
     * 保留 Spring 提供的字段路径、对象级错误和校验顺序。
     *
     * @param ex 带绑定结果的请求异常
     * @return 合并后的错误提示，空结果使用通用校验消息
     */
    static String from(BindException ex) {
        ExceptionList<String> messages = new ExceptionList<>();
        for (var error : ex.getAllErrors()) {
            messages.add(formatError(error, null, ex.getTarget()));
        }
        return combine(messages);
    }

    /**
     * 汇总控制器方法参数的约束错误，跨参数约束没有单独的字段前缀。
     *
     * @param ex MVC 原生方法校验异常
     * @return 可公开的参数提示，返回值校验失败时返回 null 交由系统错误分支处理
     */
    static String from(HandlerMethodValidationException ex) {
        if (ex.isForReturnValue()) {
            return null;
        }
        ExceptionList<String> messages = new ExceptionList<>();
        for (ParameterValidationResult result : ex.getParameterValidationResults()) {
            String name = parameterName(result.getMethodParameter());
            for (MessageSourceResolvable error : result.getResolvableErrors()) {
                messages.add(formatError(error, name, result.getArgument()));
            }
        }
        for (MessageSourceResolvable error : ex.getCrossParameterValidationResults()) {
            messages.add(formatError(error, null, null));
        }
        return combine(messages);
    }

    /**
     * 处理代理或显式校验产生的约束异常，路径中仅公开参数和属性名，省略内部方法名。
     *
     * @param ex Jakarta 校验异常
     * @return 当前语言的约束提示，包含返回值约束时返回 null
     */
    static String from(ConstraintViolationException ex) {
        ExceptionList<String> messages = new ExceptionList<>();
        for (ConstraintViolation<?> violation : ex.getConstraintViolations()) {
            String name = null;
            for (Path.Node node : violation.getPropertyPath()) {
                if (node.getKind() == ElementKind.RETURN_VALUE) {
                    return null;
                }
                if (node.getKind() == ElementKind.PROPERTY || node.getKind() == ElementKind.PARAMETER) {
                    name = node.getName();
                }
            }
            messages.add(format(name, violation.getLeafBean(), violation.getMessage()));
        }
        return combine(messages);
    }

    /**
     * 优先取客户端使用的外部名称，未声明别名时沿用可用的 Java 参数名。
     *
     * @param parameter 正在校验的方法参数
     * @return 可公开的参数名，编译产物中缺少名称且没有显式声明时返回 null
     */
    private static String parameterName(MethodParameter parameter) {
        RequestParam query = parameter.getParameterAnnotation(RequestParam.class);
        if (query != null) {
            return StrUtil.firstNonBlank(query.name(), query.value(), parameter.getParameterName());
        }
        PathVariable path = parameter.getParameterAnnotation(PathVariable.class);
        if (path != null) {
            return StrUtil.firstNonBlank(path.name(), path.value(), parameter.getParameterName());
        }
        RequestHeader header = parameter.getParameterAnnotation(RequestHeader.class);
        if (header != null) {
            return StrUtil.firstNonBlank(header.name(), header.value(), parameter.getParameterName());
        }
        return parameter.getParameterName();
    }

    /**
     * 普通约束使用校验器已插值的提示，绑定错误的默认提示可能带有原始输入和转换异常，需要替换。
     *
     * @param error 字段、对象或方法参数的错误描述
     * @param name 非字段错误可用的参数名，对象级错误允许为空
     * @param target 绑定目标，可为空；级联校验时优先使用实际发生错误的对象
     * @return 供客户端显示的单条错误提示
     */
    private static String formatError(MessageSourceResolvable error, String name, Object target) {
        if (error instanceof FieldError field) {
            name = field.getField();
            if (field.isBindingFailure()) {
                return I18nUtils.getMessage(BusCode.A00068, name);
            }
            if (field.contains(ConstraintViolation.class)) {
                target = field.unwrap(ConstraintViolation.class).getLeafBean();
            }
        } else {
            target = null;
        }
        String message = error.getDefaultMessage();
        /*
         * 自定义 Validator 可只用 reject 或 rejectValue 登记消息码。
         * 依照 Spring 给出的顺序先查对象、字段专用键，最后查通用键，不拼接绑定的原始值。
         */
        String[] codes = error.getCodes();
        if (StrUtil.isBlank(message) && codes != null) {
            for (String code : codes) {
                message = I18nUtils.getMessage(code);
                if (StrUtil.isNotBlank(message)) {
                    break;
                }
            }
        }
        return format(name, target, message);
    }

    /**
     * 兼容未由校验器解析的花括号资源键，缺失翻译时避免将资源键直接展示给用户。
     *
     * @param name 字段路径或参数名称，对象级校验允许为空
     * @param target 可空的字段所属对象，仅用来查找注解
     * @param message 原始提示或消息键，允许为空
     * @return 沿用历史字段前缀格式的提示
     */
    private static String format(String name, Object target, String message) {
        if (StrUtil.isWrap(message, SP.LEFT_BRACE, SP.RIGHT_BRACE)) {
            message = I18nUtils.getMessage(StrUtil.unWrap(message, SP.LEFT_BRACE, SP.RIGHT_BRACE));
        }
        if (StrUtil.isBlank(message)) {
            message = I18nUtils.getMessage(BusCode.A00069);
        }
        if (StrUtil.isBlank(name)) {
            return message;
        }
        String label = fieldLabel(name, target);
        return "【" + name + (StrUtil.isBlank(label) ? SP.EMPTY : SP.DASH + label) + "】" + message;
    }

    /**
     * 用字段所属类型读取文档注解，嵌套属性仅取路径最后一段查找字段，展示时仍保留完整路径。
     *
     * @param name 非空的公开字段路径
     * @param target 发生校验错误的对象，没有绑定对象时可为空
     * @return 解析后的字段说明，不适合当前语言或没有注解时返回空串
     */
    private static String fieldLabel(String name, Object target) {
        if (target == null) {
            return SP.EMPTY;
        }
        String simpleName = name.substring(name.lastIndexOf(SP.DOT) + 1);
        Field field = ReflectUtil.getField(target.getClass(), simpleName);
        if (field == null) {
            return SP.EMPTY;
        }
        Schema schema = field.getAnnotation(Schema.class);
        Desc desc = field.getAnnotation(Desc.class);
        String label = schema == null ? SP.EMPTY : schema.description();
        if (StrUtil.isBlank(label) && desc != null) {
            label = desc.value();
        }
        if (StrUtil.isWrap(label, SP.LEFT_BRACE, SP.RIGHT_BRACE)) {
            return I18nUtils.getMessage(StrUtil.unWrap(label, SP.LEFT_BRACE, SP.RIGHT_BRACE));
        }
        /*
         * 历史模型将中文说明直接写入注解，仅在中文请求中追加。
         * 其他语言使用字段路径或显式配置的资源键，避免混入固定中文。
         */
        return Locale.CHINESE.getLanguage().equals(LocaleContextHolder.getLocale().getLanguage())
                ? label : SP.EMPTY;
    }

    /**
     * 合并同一次异常中的提示，避免自定义校验器未提供错误时返回空消息。
     *
     * @param messages 本次校验收集到的非空列表，可没有元素
     * @return 单行错误消息
     */
    private static String combine(ExceptionList<String> messages) {
        if (messages.isEmpty()) {
            return I18nUtils.getMessage(BusCode.A00069);
        }
        /*
         * 英文资源常以句号结尾，使用空格分隔可避免句号后紧跟逗号。
         * 其他语言沿用历史异常列表的拼接方式。
         */
        if (Locale.ENGLISH.getLanguage().equals(LocaleContextHolder.getLocale().getLanguage())) {
            return String.join(SP.SPACE, messages);
        }
        return messages.toString();
    }
}
