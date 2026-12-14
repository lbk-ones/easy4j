package {{package}}.controller.req;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 新增笔记请求，主键由服务端生成。
 */
@Getter
@Setter
@Schema(name = "NoteControllerReq", description = "新增笔记请求，主键由服务端生成")
public class NoteControllerReq {
    @NotBlank
    @Size(max = 255)
    @Schema(title = "笔记正文", maxLength = 255, example = "Hello Easy4j")
    private String content;
}
