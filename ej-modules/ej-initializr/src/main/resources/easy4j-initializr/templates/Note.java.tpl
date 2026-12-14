package {{package}}.domains;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

/**
 * 仅保存在当前进程中的笔记。
 */
@Getter
@Setter
@Schema(name = "Note", description = "仅保存在当前进程中的笔记")
public class Note {
    @Schema(description = "笔记编号", example = "1")
    private Long id;

    @Schema(description = "笔记正文", maxLength = 255)
    private String content;
}
