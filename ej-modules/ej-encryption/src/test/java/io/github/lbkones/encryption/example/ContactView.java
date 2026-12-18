package io.github.lbkones.encryption.example;

import io.github.lbkones.encryption.annotation.MaskField;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

/**
 * 验证字段脱敏和长内容分块的测试响应，每次请求单独构造。
 */
@Getter
@Setter
@Schema(description = "联系方式")
public class ContactView {

    @Schema(description = "手机号码")
    @MaskField(prefixLength = 3, suffixLength = 4)
    private String phone;

    @Schema(description = "用于验证多块传输的备注")
    private String note;
}
