package {{package}}.controller.req;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 修改笔记请求，编号由路径确定。
 */
@Getter
@Setter
@Schema(name = "NoteUpdateControllerReq", description = "修改笔记请求，编号由路径确定")
public class NoteUpdateControllerReq {
    @NotBlank
    @Size(max = 255)
    @Schema(title = "笔记正文", maxLength = 255, example = "Hello Easy4j")
    private String content;
}
