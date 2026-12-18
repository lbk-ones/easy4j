package {{package}}.mapper;

import {{package}}.domains.Note;
import io.github.lbkones.dbaccess.orm.IDBAccessBase;

/**
 * 由 Easy4j ORM 创建代理，单表操作直接使用类型化接口。
 */
public interface NoteMapper extends IDBAccessBase<Note> {
}
