package {{package}}.service;

import {{package}}.controller.req.NoteControllerReq;
import {{package}}.controller.req.NotePageControllerReq;
import {{package}}.controller.req.NoteUpdateControllerReq;
import {{package}}.dto.NoteDto;
{{serviceImports}}
/**
 * 提供笔记业务操作，HTTP 结果由控制器统一包装。
 */
public interface INoteService{{extendsService}} {

    /**
     * 创建笔记并分配主键。
     *
     * @param request 已校验的新增参数
     * @return 包含新编号的笔记
     */
    NoteDto createNote(NoteControllerReq request);

    /**
     * 更新已存在的笔记。
     *
     * @param id 笔记主键
     * @param request 已校验的正文
     */
    void updateNote(long id, NoteUpdateControllerReq request);

    /**
     * 删除已存在的笔记。
     *
     * @param id 笔记主键
     */
    void deleteNote(long id);

    /**
     * 按主键获取详情，未找到时抛出业务异常。
     *
     * @param id 笔记主键
     * @return 笔记详情
     */
    NoteDto getNote(long id);

    /**
     * 按编号升序查询指定页。
     *
     * @param request 页码从 1 开始，每页最多 100 条
     * @return 当前页的公开数据
     */
    {{pageType}} pageNotes(NotePageControllerReq request);
}
