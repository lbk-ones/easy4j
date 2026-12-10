package easy4j.infra.dbaccess.dll.op;

/**
 * JDBC 用于区分数据库对象的标识，不携带 SQL 标识符外层引号。
 *
 * @param catalog 数据库目录，MySQL 中通常对应数据库名
 * @param schema 表所在模式，数据库不使用此维度时可以为空
 * @param name 表或视图名，构造范围标识时允许为空
 */
public record TableIdentity(String catalog, String schema, String name) {
}
