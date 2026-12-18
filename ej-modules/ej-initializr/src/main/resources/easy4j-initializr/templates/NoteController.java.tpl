package {{package}}.controller;

import {{package}}.controller.req.NoteControllerReq;
import {{package}}.controller.req.NotePageControllerReq;
import {{package}}.controller.req.NoteUpdateControllerReq;
import {{package}}.dto.NoteDto;
import {{package}}.service.INoteService;
import io.github.lbkones.common.header.EasyResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
{{controllerImports}}
/**
 * 提供笔记示例接口，负责入参校验和统一结果包装。上线前应加入访问控制。
 */
@RestController
@Tag(name = "笔记管理")
@RequestMapping("/api/notes")
public class NoteController {

    private final INoteService service;

    /**
     * 注入当前应用的笔记服务。
     *
     * @param service 容器管理的业务服务
     */
    public NoteController(INoteService service) {
        this.service = service;
    }

    /**
     * 新增笔记。
     *
     * @param request 通过校验的笔记请求
     * @return 包含主键的笔记
     */
    @Operation(summary = "新增笔记", operationId = "createNote")
    {{createNote}}{{write}}@PostMapping
    public EasyResult<NoteDto> createNote(@Valid @RequestBody NoteControllerReq request) {
        return EasyResult.ok(service.createNote(request));
    }

    /**
     * 修改笔记。
     *
     * @param id 笔记主键
     * @param request 通过校验的笔记请求
     * @return 操作结果，成功时无附加数据
     */
    @Operation(summary = "修改笔记", operationId = "updateNote")
    {{updateNote}}{{write}}@PutMapping("/{id}")
    public EasyResult<Void> updateNote(@PathVariable("id") long id,
            @Valid @RequestBody NoteUpdateControllerReq request) {
        service.updateNote(id, request);
        return EasyResult.ok(null);
    }

    /**
     * 删除笔记。
     *
     * @param id 笔记主键
     * @return 操作结果，成功时无附加数据
     */
    @Operation(summary = "删除笔记", operationId = "deleteNote")
    {{deleteNote}}{{write}}@DeleteMapping("/{id}")
    public EasyResult<Void> deleteNote(@PathVariable("id") long id) {
        service.deleteNote(id);
        return EasyResult.ok(null);
    }

    /**
     * 读取笔记详情。
     *
     * @param id 笔记主键
     * @return 笔记详情
     */
    @Operation(summary = "读取笔记详情", operationId = "getNote")
    {{getNote}}@GetMapping("/{id}")
    public EasyResult<NoteDto> getNote(@PathVariable("id") long id) {
        return EasyResult.ok(service.getNote(id));
    }

    /**
     * 按编号升序分页查询笔记。
     *
     * @param request 通过校验的分页条件
     * @return 指定页的笔记数据
     */
    @Operation(summary = "按编号升序分页查询笔记", operationId = "pageNotes")
    {{pageNotes}}@PostMapping("/page")
    public EasyResult<{{pageType}}> pageNotes(@Valid @RequestBody NotePageControllerReq request) {
        return EasyResult.ok(service.pageNotes(request));
    }
}
