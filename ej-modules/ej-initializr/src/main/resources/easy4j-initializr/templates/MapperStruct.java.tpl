package {{package}}.mapstruct;

import {{package}}.controller.req.NoteControllerReq;
import {{package}}.controller.req.NoteUpdateControllerReq;
import {{package}}.domains.Note;
import {{package}}.dto.NoteDto;
import io.github.lbkones.mapstruct.TransferMapper;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.factory.Mappers;

import java.util.List;

/**
 * 编译期生成无状态映射器，仅允许请求写入正文。内部字段由服务管理。
 */
@Mapper(uses = {TransferMapper.class})
public interface MapperStruct {

    MapperStruct instance = Mappers.getMapper(MapperStruct.class);

    /**
     * 按允许写入的字段创建新实体。
     *
     * @param request 通过校验的新增请求
     * @return 尚未分配主键的笔记
     */
    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "content", source = "content")
    Note toEntity(NoteControllerReq request);

    /**
     * 仅修改正文，保留服务端确定的主键。
     *
     * @param request 通过校验的更新请求
     * @param note 本次更新的独立实体
     */
    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "content", source = "content")
    void update(NoteUpdateControllerReq request, @MappingTarget Note note);

    /**
     * 隔离内部实体与对外响应。
     *
     * @param note 笔记实体
     * @return 对应的笔记数据，输入为空时返回空
     */
    NoteDto toDto(Note note);

    /**
     * 转换当前页的实体并保留查询顺序。
     *
     * @param notes 当前页记录
     * @return 可公开的笔记列表
     */
    List<NoteDto> toDtos(List<Note> notes);
}
