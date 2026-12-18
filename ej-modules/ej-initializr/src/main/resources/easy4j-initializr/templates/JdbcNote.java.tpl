package {{package}}.domains;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;
import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcTable;

/**
 * 示例笔记表实体。
 */
@Getter
@Setter
@Schema(name = "Note", description = "示例笔记表实体")
@JdbcTable(name = "sample_note")
public class Note {
    @Schema(description = "笔记编号", example = "1")
    @JdbcColumn(name = "id", isPrimaryKey = true, autoIncrement = true)
    private Long id;

    @Schema(description = "笔记正文", maxLength = 255)
    @JdbcColumn(name = "content")
    private String content;
}
