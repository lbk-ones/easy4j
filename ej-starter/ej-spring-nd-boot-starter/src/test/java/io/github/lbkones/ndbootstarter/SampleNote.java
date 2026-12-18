package io.github.lbkones.ndbootstarter;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * OpenAPI 测试接口的笔记请求与响应模型，用于验证默认和分组文档的模型引用。
 */
@Data
@Schema(name = "SampleNote", description = "笔记")
public class SampleNote {

    @Schema(description = "笔记正文")
    private String content;
}
