package {{package}}.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

/**
 * 笔记接口允许返回的公开字段。
 */
@Getter
@Setter
@Schema(name = "NoteDto", description = "笔记接口允许返回的公开字段")
public class NoteDto {
    @Schema(description = "笔记编号", example = "1")
    private Long id;

    @Schema(description = "笔记正文", maxLength = 255)
    private String content;
}
