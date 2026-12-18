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

import java.util.List;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 按编号有序保存笔记。并发写入以主键为粒度，关闭容器后数据清空。
 */
@Service
public class NoteServiceImpl implements INoteService {
    private final AtomicLong sequence = new AtomicLong();
    private final ConcurrentSkipListMap<Long, Note> notes = new ConcurrentSkipListMap<>();

    /**
     * 新增笔记。
     *
     * @param request 通过校验的笔记请求
     * @return 包含主键的笔记
     */
    @Override
    public NoteDto createNote(NoteControllerReq request) {
        Note note = MapperStruct.instance.toEntity(request);
        note.setId(sequence.incrementAndGet());
        notes.put(note.getId(), note);
        return MapperStruct.instance.toDto(note);
    }

    /**
     * 修改笔记。
     *
     * @param id 笔记主键
     * @param request 通过校验的笔记请求
     */
    @Override
    public void updateNote(long id, NoteUpdateControllerReq request) {
        /*
         * 用新对象原子替换已存在的值，避免并发读取到正在修改的对象。
         */
        Note note = new Note();
        note.setId(id);
        MapperStruct.instance.update(request, note);
        CheckUtils.checkTrue(notes.replace(id, note) == null, "NOTE_NOT_FOUND", String.valueOf(id));
    }

    /**
     * 删除笔记。
     *
     * @param id 笔记主键
     */
    @Override
    public void deleteNote(long id) {
        CheckUtils.checkTrue(notes.remove(id) == null, "NOTE_NOT_FOUND", String.valueOf(id));
    }

    /**
     * 读取笔记详情。
     *
     * @param id 笔记主键
     * @return 笔记详情
     */
    @Override
    public NoteDto getNote(long id) {
        Note note = notes.get(id);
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
        long offset = (request.getPageNo() - 1L) * request.getPageSize();
        var page = notes.values().stream().skip(offset).limit(request.getPageSize()).toList();
        return MapperStruct.instance.toDtos(page);
    }
}
