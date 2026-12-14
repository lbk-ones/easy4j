package {{package}}.controller.req;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/**
 * 分页查询笔记，按编号升序返回。
 */
@Getter
@Setter
@Schema(name = "NotePageControllerReq", description = "分页查询笔记，按编号升序返回")
public class NotePageControllerReq {
    @Min(1)
    @Schema(title = "页码，从 1 开始", example = "1")
    private int pageNo = 1;

    @Min(1)
    @Max(100)
    @Schema(title = "每页记录数，最多 100 条", example = "10")
    private int pageSize = 10;
}
