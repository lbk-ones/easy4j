package {{package}}.service.impl;

import {{package}}.controller.req.NoteControllerReq;
import {{package}}.controller.req.NotePageControllerReq;
import {{package}}.controller.req.NoteUpdateControllerReq;
import {{package}}.dto.NoteDto;
import {{package}}.service.INoteService;
import {{package}}.domains.Note;
import {{package}}.mapstruct.MapperStruct;
import io.github.lbkones.common.header.CheckUtils;
import org.springframework.stereotype.Service;
import {{package}}.mapper.NoteMapper;
import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.domain.PageRes;
import io.github.lbkones.dbaccess.orm.base.ServiceImpl;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;
import org.springframework.transaction.annotation.Transactional;

/**
 * 通过 Easy4j ORM 读写笔记，事务由 Spring 代理管理，每次调用单独构造查询条件。
 */
@Service
public class NoteServiceImpl extends ServiceImpl<NoteMapper, Note> implements INoteService {

    /**
     * 将扫描注册的笔记 Mapper 交给通用服务。
     *
     * @param mapper 当前数据源的持久层代理
     */
    public NoteServiceImpl(NoteMapper mapper) {
        super(mapper);
    }

    /**
     * 新增笔记。
     *
     * @param request 通过校验的笔记请求
     * @return 包含主键的笔记
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public NoteDto createNote(NoteControllerReq request) {
        return MapperStruct.instance.toDto(save(MapperStruct.instance.toEntity(request)));
    }

    /**
     * 修改笔记。
     *
     * @param id 笔记主键
     * @param request 通过校验的笔记请求
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateNote(long id, NoteUpdateControllerReq request) {
        Note note = new Note();
        note.setId(id);
        MapperStruct.instance.update(request, note);
        CheckUtils.checkTrue(updateById(note) != 1, "NOTE_NOT_FOUND", String.valueOf(id));
    }

    /**
     * 删除笔记。
     *
     * @param id 笔记主键
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteNote(long id) {
        CheckUtils.checkTrue(removeById(id) != 1, "NOTE_NOT_FOUND", String.valueOf(id));
    }

    /**
     * 读取笔记详情。
     *
     * @param id 笔记主键
     * @return 笔记详情
     */
    @Override
    public NoteDto getNote(long id) {
        Note note = getById(id);
        CheckUtils.checkTrue(note == null, "NOTE_NOT_FOUND", String.valueOf(id));
        return MapperStruct.instance.toDto(note);
    }

    /**
     * 按编号升序分页查询笔记。
     *
     * @param request 通过校验的分页条件
     * @return 指定页的笔记数据
     */
    @Override
    public {{pageType}} pageNotes(NotePageControllerReq request) {
        Page<Note> query = new Page<>(request.getPageNo(), request.getPageSize());
        PageRes result = page(query, WhereBuild.get().asc("id"));
        return result.setRecords(MapperStruct.instance.toDtos(result.getRecords(Note.class)));
    }
}
