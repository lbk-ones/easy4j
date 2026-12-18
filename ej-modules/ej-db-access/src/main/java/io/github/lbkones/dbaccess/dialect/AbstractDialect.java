/**
 * Copyright (c) 2025, libokun(2100370548@qq.com). All rights reserved.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * http://www.apache.org/licenses/LICENSE-2.0
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.lbkones.dbaccess.dialect;

import io.github.lbkones.pure.collection.WeakKeyCache;
import io.github.lbkones.pure.bean.BeanUtil;
import io.github.lbkones.pure.bean.BeanUtil.CopyOptions;
import io.github.lbkones.pure.bean.Convert;
import io.github.lbkones.pure.core.ObjectUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.jdbc.Wrapper;
import io.github.lbkones.pure.collection.MapUtil;
import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.common.header.CheckUtils;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.dbaccess.dll.FieldType;
import io.github.lbkones.dbaccess.dll.op.DBFieldEscapeChecker;
import io.github.lbkones.dbaccess.dll.op.meta.*;
import io.github.lbkones.dbaccess.helper.JdbcHelper;
import io.github.lbkones.dbaccess.jdbc.SQL;
import io.github.lbkones.pure.jdbc.JdbcResultUtil;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.*;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 为各数据库方言提供元数据读取、标识符处理和字段类型反向映射。
 * 实例绑定当前 JDBC 连接，释放行为由调用方指定的关闭策略决定。
 */
public abstract class AbstractDialect implements Dialect {

    public Logger log = LoggerFactory.getLogger(this.getClass());

    private static final List<String> ORACLE_ESCAPE = ListTs.asList("or", "decimal", "create", "from", "public", "union", "nowait", "raw", "to", "pctfree", "values", "default", "grant", "with", "table", "alter", "<", "select", "varchar", "any", "|", "-", "group", "identified", "/", "^", "null", "connect", "view", "distinct", "set", "by", "order", "minus", "prior", "asc", "varchar2", "all", "+", "drop", "and", "lock", "intersect", "having", "on", "update", "between", "exists", ":", "integer", "insert", "for", "char", "smallint", "=", "mode", "revoke", "else", ">", "in", "rename", "trigger", "number", "synonym", ".", "cluster", "start", "share", "of", "option", "into", "compress", "where", "*", "check", "then", "as", "[", "unique", "]", "@", ",", "long", "size", "(", "delete", "not", ")", "desc", "date", "resource", "float", "is", "like", "exclusive", "&", "!", "nocompress", "index", "null");
    private static final List<String> PG_ESCAPE = ListTs.asList("all", "analyse", "analyze", "and", "any", "array", "as", "asc", "asymmetric", "both", "case", "cast", "check", "collate", "column", "constraint", "create", "current_catalog", "current_date", "current_role", "current_time", "current_timestamp", "current_user", "default", "deferrable", "desc", "distinct", "do", "else", "end", "except", "false", "fetch", "for", "foreign", "from", "grant", "group", "having", "in", "initially", "intersect", "into", "lateral", "leading", "limit", "localtime", "localtimestamp", "not", "null", "offset", "on", "only", "or", "order", "placing", "primary", "references", "returning", "select", "session_user", "some", "symmetric", "table", "then", "to", "trailing", "true", "union", "unique", "user", "using", "variadic", "when", "where", "window", "with");
    private static final List<String> MYSQL_ESCAPE = ListTs.asList("accessible", "add", "all", "alter", "analyze", "and", "as", "asc", "asensitive", "before", "between", "bigint", "binary", "blob", "both", "by", "call", "cascade", "case", "change", "char", "character", "check", "collate", "column", "condition", "constraint", "continue", "convert", "create", "cross", "cube", "cume_dist", "current_date", "current_time", "current_timestamp", "current_user", "cursor", "database", "databases", "day_hour", "day_microsecond", "day_minute", "day_second", "dec", "decimal", "declare", "default", "delayed", "delete", "dense_rank", "desc", "describe", "deterministic", "distinct", "distinctrow", "div", "double", "drop", "dual", "each", "else", "elseif", "empty", "enclosed", "escaped", "except", "exists", "exit", "explain", "false", "fetch", "first_value", "float", "float4", "float8", "for", "force", "foreign", "from", "fulltext", "function", "generated", "get", "grant", "group", "grouping", "groups", "having", "high_priority", "hour_microsecond", "hour_minute", "hour_second", "if", "ignore", "in", "index", "infile", "inner", "inout", "insensitive", "insert", "int", "int1", "int2", "int3", "int4", "int8", "integer", "intersect", "interval", "into", "io_after_gtids", "io_before_gtids", "is", "iterate", "join", "json_table", "key", "keys", "kill", "lag", "last_value", "lateral", "lead", "leading", "leave", "left", "like", "limit", "linear", "lines", "load", "localtime", "localtimestamp", "lock", "long", "longblob", "longtext", "loop", "low_priority", "master_bind", "master_ssl_verify_server_cert", "match", "maxvalue", "mediumblob", "mediumint", "mediumtext", "middleint", "minute_microsecond", "minute_second", "mod", "modifies", "natural", "not", "no_write_to_binlog", "nth_value", "ntile", "null", "numeric", "of", "on", "optimize", "optimizer_costs", "option", "optionally", "or", "order", "out", "outer", "outfile", "over", "partition", "percent_rank", "precision", "primary", "procedure", "purge", "range", "rank", "read", "reads", "read_write", "real", "recursive", "references", "regexp", "release", "rename", "repeat", "replace", "require", "resignal", "restrict", "return", "revoke", "right", "rlike", "row", "rows", "row_number", "schema", "schemas", "second_microsecond", "select", "sensitive", "separator", "set", "show", "signal", "smallint", "spatial", "specific", "sql", "sqlexception", "sqlstate", "sqlwarning", "sql_big_result", "sql_calc_found_rows", "sql_small_result", "ssl", "starting", "stored", "straight_join", "system", "table", "terminated", "then", "tinyblob", "tinyint", "tinytext", "to", "trailing", "trigger", "true", "undo", "union", "unique", "unlock", "unsigned", "update", "usage", "use", "using", "utc_date", "utc_time", "utc_timestamp", "values", "varbinary", "varchar", "varcharacter", "varying", "virtual", "when", "where", "while", "window", "with", "write", "xor", "year_month", "zerofill");
    private static final List<String> H2_ESCAPE = ListTs.asList("all", "and", "any", "array", "as", "asymmetric", "authorization", "between", "both", "case", "cast", "check", "constraint", "cross", "current_catalog", "current_date", "current_path", "current_role", "current_schema", "current_time", "current_timestamp", "current_user", "day", "default", "distinct", "else", "end", "except", "exists", "false", "fetch", "for", "foreign", "from", "full", "group", "groups", "having", "hour", "if", "ilike", "in", "inner", "intersect", "interval", "is", "join", "key", "leading", "left", "like", "limit", "localtime", "localtimestamp", "minus", "minute", "month", "natural", "not", "null", "offset", "on", "or", "order", "over", "partition", "primary", "qualify", "range", "regexp", "right", "row", "rownum", "rows", "second", "select", "session_user", "set", "some", "symmetric", "system_user", "table", "to", "top", "ms", "cs", "trailing", "true", "uescape", "union", "unique", "unknown", "user", "using", "value", "values", "when", "where", "window", "with", "year", "_rowid_");
    private static final List<String> MSSQL_ESCAPE = ListTs.asList("add", "external", "procedure", "all", "fetch", "public", "alter", "file", "raiserror", "and", "fillfactor", "read", "any", "for", "readtext", "as", "foreign", "reconfigure", "asc", "freetext", "references", "authorization", "freetexttable", "replication", "backup", "from", "restore", "begin", "full", "restrict", "between", "function", "return", "break", "goto", "revert", "browse", "grant", "revoke", "bulk", "group", "right", "by", "having", "rollback", "cascade", "holdlock", "rowcount", "case", "identity", "rowguidcol", "check", "identity_insert", "rule", "checkpoint", "identitycol", "save", "close", "if", "schema", "clustered", "in", "securityaudit", "coalesce", "index", "select", "collate", "inner", "semantickeyphrasetable", "column", "insert", "semanticsimilaritydetailstable", "commit", "intersect", "semanticsimilaritytable", "compute", "into", "session_user", "constraint", "is", "set", "contains", "join", "setuser", "containstable", "key", "shutdown", "continue", "kill", "some", "convert", "left", "statistics", "create", "like", "system_user", "cross", "lineno", "table", "current", "load", "tablesample", "current_date", "merge", "textsize", "current_time", "national", "then", "current_timestamp", "nocheck", "to", "current_user", "nonclustered", "top", "cursor", "not", "tran", "database", "null", "transaction", "dbcc", "nullif", "trigger", "deallocate", "of", "truncate", "declare", "off", "try_convert", "default", "offsets", "tsequal", "delete", "on", "union", "deny", "open", "unique", "desc", "opendatasource", "unpivot", "disk", "openquery", "update", "distinct", "openrowset", "updatetext", "distributed", "openxml", "use", "double", "option", "user", "drop", "or", "values", "dump", "order", "varying", "else", "outer", "view", "end", "over", "waitfor", "errlvl", "percent", "when", "escape", "pivot", "where", "except", "plan", "while", "exec", "precision", "with", "execute", "primary", "within group", "exists", "print", "writetext", "exit", "proc");

    private static final List<String> DB2_ESCAPE = ListTs.asList("activate","double","locale","result","wlm","add","drop","localtime","result_set_locator","write","after","dssize","localtimestamp","return","xmlelement","alias","dynamic","locator","returns","xmlexists","all","each","locators","revoke","xmlnamespaces","allocate","editproc","lock","right","year","allow","else","lockmax","role","years","alter","elseif","locksize","rollback","and","enable","long","round_ceiling","any","encoding","loop","round_down","as","encryption","maintained","round_floor","asensitive","end","materialized","round_half_down","associate","end-exec","maxvalue","round_half_even","asutime","ending","microsecond","round_half_up","at","erase","microseconds","round_up","attributes","escape","minute","routine","audit","every","minutes","row","authorization","except","minvalue","rownumber","aux","exception","mode","rows","auxiliary","excluding","modifies","rowset","before","exclusive","month","row_number","begin","execute","months","rrn","between","exists","nan","run","binary","exit","new","savepoint","bufferpool","explain","new_table","schema","by","extended","nextval","scratchpad","cache","external","no","scroll","call","extract","nocache","search","called","fenced","nocycle","second","capture","fetch","nodename","seconds","cardinality","fieldproc","nodenumber","secqty","cascaded","file","nomaxvalue","security","case","final","nominvalue","select","cast","first1","none","sensitive","ccsid","for","noorder","sequence","char","foreign","normalized","session","character","free","not2","session_user","check","from","notnull","set","clone","full","null","signal","close","function","nulls","simple","cluster","general","numparts","snan","collection","generated","obid","some","collid","get","of","source","column","global","off","specific","comment","go","offset","sql","commit","goto","old","sqlid","concat","grant","old_table","stacked","condition","graphic","on","standard","connect","group","open","start","connection","handler","optimization","starting","constraint","hash","optimize","statement","contains","hashed_value","option","static","continue","having","or","statment","count","hint","order","stay","count_big","hold","out","stogroup","create","hour","outer","stores","cross","hours","over","style","current","identity","overriding","substring","current_date","if","package","summary","current_lc_ctype","immediate","padded","synonym","current_path","import","pagesize","sysfun","current_schema","in","parameter","sysibm","current_server","including","part","sysproc","current_time","inclusive","partition","system","current_timestamp","increment","partitioned","system_user","current_timezone","index","partitioning","table","current_user","indicator","partitions","tablespace","cursor","indicators","password","then","cycle","inf","path","time","data","infinity","percent","timestamp","database","inherit","piecesize","to","datapartitionname","inner","plan","transaction","datapartitionnum","inout","position","trigger","date","insensitive","precision","trim","day","insert","prepare","truncate","days","integrity","prevval","type","db2general","intersect","primary","undo","db2genrl","into","priqty","union","db2sql","is","privileges","unique","dbinfo","isnull","procedure","until","dbpartitionname","isobid","program","update","dbpartitionnum","isolation","psid","usage","deallocate","iterate","public","user","declare","jar","query","using","default","java","queryno","validproc","defaults","join","range","value","definition","keep","rank","values","delete","key","read","variable","denserank","label","reads","variant","dense_rank","language","recovery","vcat","describe","last3","references","version","descriptor","lateral","referencing","view","deterministic","lc_ctype","refresh","volatile","diagnostics","leave","release","volumes","disable","left","rename","when","disallow","like","repeat","whenever","disconnect","limit","reset","where","distinct","linktype","resignal","while","do","local","restart","with","document","localdate","restrict","without","abs","grouping","regr_intercept","are","int","regr_r2","array","integer","regr_slope","asymmetric","intersection","regr_sxx","atomic","interval","regr_sxy","avg","large","regr_syy","bigint","leading","rollup","blob","ln","scope","boolean","lower","similar","both","match","smallint","ceil","max","specifictype","ceiling","member","sqlexception","char_length","merge","sqlstate","character_length","method","sqlwarning","clob","min","sqrt","coalesce","mod","stddev_pop","collate","module","stddev_samp","collect","multiset","submultiset","convert","national","sum","corr","natural","symmetric","corresponding","nchar","tablesample","covar_pop","nclob","timezone_hour","covar_samp","normalize","timezone_minute","cube","nullif","trailing","cume_dist","numeric","translate","current_default_transform_group","octet_length","translation","current_role","only","treat","current_transform_group_for_type","overlaps","true","dec","overlay","uescape","decimal","percent_rank","unknown","deref","percentile_cont","unnest","element","percentile_disc","upper","exec","power","var_pop","exp","real","var_samp","false","recursive","varbinary","filter","ref","varchar","float","regr_avgx","varying","floor","regr_avgy","width_bucket","fusion","regr_count","window","within");

    // cache 30 minutes
    private static final WeakKeyCache<Object, Object> dynamicColumnCache = new WeakKeyCache<>(30 * 60 * 1000L);

    public static Map<String, Wrapper> dbVsWrapper = MapUtil.newHashMap();

    static {
        dbVsWrapper.put(DbType.MYSQL.getDb(), new Wrapper('`', '`'));
        dbVsWrapper.put(DbType.ORACLE.getDb(), new Wrapper('"', '"'));
        dbVsWrapper.put(DbType.H2.getDb(), new Wrapper('"', '"'));
        dbVsWrapper.put(DbType.SQLITE.getDb(), new Wrapper('"', '"'));
        dbVsWrapper.put(DbType.POSTGRE_SQL.getDb(), new Wrapper('"', '"'));
        dbVsWrapper.put(DbType.SQL_SERVER.getDb(), new Wrapper('[', ']'));
        dbVsWrapper.put(DbType.DB2.getDb(), new Wrapper('"', '"'));
        DatabaseVariants.VARIANTS.forEach((type, variant) ->
                dbVsWrapper.put(type, dbVsWrapper.get(variant.baseType().getDb())));
        dbVsWrapper = Collections.unmodifiableMap(dbVsWrapper);
    }


    // 执行完毕释放连接 默认不释放
    private boolean isCloseConnection = false;

    /**
     * 当前方言借用的连接。子类可查询产品特有的元数据，连接仍由外层调用者管理。
     */
    protected final Connection connection;

    /**
     * 方言实例仅绑定一个连接，频繁渲染列名时不必反复解包连接池代理。
     */
    private String resolvedDbType;

    /**
     * 保存当前访问借用的连接，生命周期由调用方控制。
     *
     * @param connection 用于读取当前数据库元数据的连接
     */
    public AbstractDialect(Connection connection) {
        this.connection = connection;
    }

    /**
     * 解析元数据中的列类型，忽略井号后附加的列宽。依赖列宽的特殊类型由具体方言处理。
     *
     * @param typeName JDBC 类型名，可附带井号和列宽，也可为空
     * @param lookup 当前数据库的类型名查找方法，未命中时返回 null
     * @return 类型声明中的首选 Java 类型，未命中时返回 null
     */
    protected static Class<?> resolveJavaType(String typeName, Function<String, ? extends FieldType> lookup) {
        String name = ListTs.get(StrUtil.splitFields(typeName, "#"), 0);
        FieldType type = lookup.apply(name);
        return type == null ? null : type.preferredJavaType();
    }

    @Override
    public void setCloseConnection(boolean closeConnection) {
        isCloseConnection = closeConnection;
    }

    /**
     * 为表、列和版本缓存区分产品及连接范围，避免不同方言共用同名对象。
     *
     * @param connection 本次查询使用的非空连接
     * @param prefix 包含操作类别和查询条件的前缀
     * @return 缓存键，元数据不可读时返回空值并跳过缓存
     */
    public String getCacheKeyFromConnection(Connection connection, String prefix) {
        String cachekey = null;
        try {
            DatabaseMetaData metaData = connection.getMetaData();
            String url = metaData.getURL();
            cachekey = prefix + JdbcHelper.getDatabaseType(connection) + ":" + url
                    + ":" + connection.getCatalog() + ":" + connection.getSchema();
        } catch (SQLException ignored) {

        }
        return cachekey;
    }

    /**
     * 获取当前实例绑定的真实产品。首次解析沿用元数据查询的关闭约定。
     *
     * @return 实际产品标识，未匹配时为空
     */
    @Override
    public String getDbType() {
        /*
         * 产品类型由连接识别器按物理连接缓存，不能再用 URL 和模式覆盖路由结果。
         */
        if (resolvedDbType == null) {
            resolvedDbType = callback(() -> JdbcHelper.getDatabaseType(connection), null, String.class);
        }
        return resolvedDbType;
    }

    @Override
    public String getConnectionCatalog() {
        try {
            return this.connection.getCatalog();
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public String getConnectionSchema() {
        try {
            return this.connection.getSchema();
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    private void check() {
        CheckUtils.notNull(connection, "OpMeta of connection");
    }

    @Override
    public int getMajorVersion() {
        String cacheKey = getCacheKeyFromConnection(connection, "getMajorVersion-");
        return callback(() -> {
            DatabaseMetaData metaData = this.connection.getMetaData();
            return metaData.getDatabaseMajorVersion();
        }, cacheKey, int.class);
    }

    @Override
    public int getMinorVersion() {
        String cacheKey = getCacheKeyFromConnection(connection, "getMinorVersion-");
        return callback(() -> {
            DatabaseMetaData metaData = this.connection.getMetaData();
            return metaData.getDatabaseMinorVersion();
        }, cacheKey, int.class);
    }

    @Override
    public String getProductVersion() {
        String cacheKey = getCacheKeyFromConnection(connection, "getProductVersion-");
        return callback(() -> {
            DatabaseMetaData metaData = this.connection.getMetaData();
            return metaData.getDatabaseProductVersion();
        }, cacheKey, String.class);
    }

    @Override
    public List<TableMetadata> getAllTableInfo() {
        String cacheKey = getCacheKeyFromConnection(connection, "get-all-table-info-");
        return callbackList(() -> {
            DatabaseMetaData metaData = this.connection.getMetaData();
            String catalog = this.connection.getCatalog();
            String schema = this.connection.getSchema();
            ResultSet tables = metaData.getTables(catalog, schema, null, new String[]{"TABLE", "VIEW"});
            try {
                List<Map<String, Object>> handle = JdbcResultUtil.readMaps(tables);
                List<TableMetadata> map = ListTs.map(handle, e -> BeanUtil.mapToBean(e, TableMetadata.class, new CopyOptions(true, true, Set.of(), true, false)));
                handlerTableMetaData(map);
                map = ListTs.distinct(map, TableMetadata::getTableName);
                return map;
            } finally {
                JdbcHelper.close(tables);
            }
        }, cacheKey, TableMetadata.class);
    }

    @Override
    public List<TableMetadata> getAllTableInfoByTableType(String tableNamePattern, String[] tableType) {
        if (ListTs.isEmpty(tableType)) return ListTs.newList();
        String cacheKey = getCacheKeyFromConnection(connection, "getAllTableInfoByTableType-" + tableNamePattern + Arrays.toString(tableType));
        return callbackList(() -> {
            DatabaseMetaData metaData = this.connection.getMetaData();
            String catalog = this.connection.getCatalog();
            String schema = this.connection.getSchema();
            ResultSet tables = metaData.getTables(catalog, schema, tableNamePattern, tableType);
            try {
                List<Map<String, Object>> handle = JdbcResultUtil.readMaps(tables);
                List<TableMetadata> map = ListTs.map(handle, e -> BeanUtil.mapToBean(e, TableMetadata.class, new CopyOptions(true, true, Set.of(), true, false)));
                handlerTableMetaData(map);
                map = ListTs.distinct(map, TableMetadata::getTableName);
                return map;
            } finally {
                JdbcHelper.close(tables);
            }
        }, cacheKey, TableMetadata.class);
    }

    @Override
    public List<TableMetadata> getAllTableInfoByTableTypeNoCache(@Nullable String tableNamePattern, String[] tableType) {
        ResultSet tables = null;
        try {
            DatabaseMetaData metaData = this.connection.getMetaData();
            String catalog = this.connection.getCatalog();
            String schema = this.connection.getSchema();
            tables = metaData.getTables(catalog, schema, tableNamePattern, tableType);
            List<Map<String, Object>> handle = JdbcResultUtil.readMaps(tables);
            List<TableMetadata> map = ListTs.map(handle, e -> BeanUtil.mapToBean(e, TableMetadata.class, new CopyOptions(true, true, Set.of(), true, false)));
            handlerTableMetaData(map);
            map = ListTs.distinct(map, TableMetadata::getTableName);
            return map;
        } catch (SQLException e) {
            throw JdbcHelper.translateSqlException("getAllTableInfoByTableTypeNoCache", null, e);
        } finally {
            JdbcHelper.close(tables);
        }
    }

    @Override
    public List<TableMetadata> getAllTableInfo(String catLog, String schema, String tableNamePattern, boolean isCache, String[] tableType) {
        if (ListTs.isEmpty(tableType)) return ListTs.newList();
        try {
            if (StrUtil.isBlank(schema)) {
                schema = this.connection.getSchema();
            }
            if (StrUtil.isBlank(catLog)) {
                catLog = this.connection.getCatalog();
            }
        } catch (Exception ignored) {

        }
        String cacheKey = null;
        if (isCache) {
            cacheKey = getCacheKeyFromConnection(connection, "getAllTableInfo2-" + catLog + schema + tableNamePattern + Arrays.toString(tableType));
        }
        final String finalCatLog = catLog;
        final String finalSchema = schema;
        return callbackList(() -> {
            DatabaseMetaData metaData = this.connection.getMetaData();
            ResultSet tables = metaData.getTables(finalCatLog, finalSchema, tableNamePattern, tableType);
            try {
                List<Map<String, Object>> handle = JdbcResultUtil.readMaps(tables);
                List<TableMetadata> map = ListTs.map(handle, e -> BeanUtil.mapToBean(e, TableMetadata.class, new CopyOptions(true, true, Set.of(), true, false)));
                map.forEach(m -> {
                    if (StrUtil.isNotBlank(finalCatLog)) m.setTableCat(finalCatLog);
                    if (StrUtil.isNotBlank(finalSchema)) m.setTableSchem(finalSchema);
                });
                handlerTableMetaData(map);
                map = ListTs.distinct(map, TableMetadata::getTableName);
                return map;
            } finally {
                JdbcHelper.close(tables);
            }
        }, cacheKey, TableMetadata.class);
    }

    @Override
    public List<TableMetadata> getTableInfos(String tableNamePattern) {
        if (StrUtil.isBlank(tableNamePattern)) {
            return ListTs.newList();
        }
        var cacheKeyPrefix = "getTableInfos-" + tableNamePattern + "-";
        String cacheKey = getCacheKeyFromConnection(connection, cacheKeyPrefix);

        return callbackList(() -> {
            DatabaseMetaData metaData = this.connection.getMetaData();
            String catalog = this.connection.getCatalog();
            String schema = this.connection.getSchema();
            ResultSet tables = metaData.getTables(catalog, schema, tableNamePattern, new String[]{"TABLE", "VIEW"});
            try {
                List<Map<String, Object>> handle = JdbcResultUtil.readMaps(tables);
                List<TableMetadata> map = ListTs.map(handle, e -> BeanUtil.mapToBean(e, TableMetadata.class, new CopyOptions(true, true, Set.of(), true, false)));
                handlerTableMetaData(map);
                map = ListTs.distinct(map, TableMetadata::getTableName);
                return map;
            } finally {
                JdbcHelper.close(tables);
            }
        }, cacheKey, TableMetadata.class);
    }

    private void handlerTableMetaData(List<TableMetadata> map) {
        String connectionCatalog = getConnectionCatalog();
        String connectionSchema = getConnectionSchema();
        String dbType = getDbType();
        Map<String, String> commentsMap = MapUtil.newHashMap();
        boolean isOracle = DbType.ORACLE.getDb().equals(dbType);
        if (isOracle) {
            commentsMap = getOracleComments();
        }
        for (TableMetadata tableMetadata : map) {
            String tableCat = tableMetadata.getTableCat();
            String tableSchem = tableMetadata.getTableSchem();

            if (StrUtil.isBlank(tableCat)) {
                tableMetadata.setTableCat(connectionCatalog);
            }
            // oracle no catalog
            if (isOracle && StrUtil.isBlank(tableMetadata.getTableCat())) {
                tableMetadata.setTableCat(connectionSchema);
            }
            if (StrUtil.isBlank(tableSchem)) {
                tableMetadata.setTableSchem(connectionSchema);
            }
            String remarks = tableMetadata.getRemarks();
            if (StrUtil.isBlank(remarks) && !commentsMap.isEmpty()) {
                String tableName = tableMetadata.getTableName();
                String s = commentsMap.get(tableName);
                if (StrUtil.isNotBlank(s)) {
                    tableMetadata.setRemarks(s);
                }
            }
        }
    }

    /**
     * 读取当前 Oracle 用户下指定表的列注释，只取元数据补全所需的两列。
     *
     * @param tableName 数据字典中的原始表名，作为值绑定
     * @return 列名到注释的映射，未填写的注释使用空串
     */
    public Map<String, String> getOracleColumnComments(String tableName) {
        String sql = new SQL().SELECT("COLUMN_NAME", "COMMENTS")
                .FROM("ALL_COL_COMMENTS")
                .WHERE("OWNER = ?", "TABLE_NAME = ?").toString();
        return readOracleComments(sql, tableName);
    }

    /**
     * 批量读取当前 Oracle 用户的表注释，排除同一视图中记录的其他对象类型。
     *
     * @return 表名到注释的映射，未填写的注释使用空串
     */
    private Map<String, String> getOracleComments() {
        String sql = new SQL().SELECT("TABLE_NAME", "COMMENTS")
                .FROM("ALL_TAB_COMMENTS")
                .WHERE("TABLE_TYPE = 'TABLE'", "OWNER = ?").toString();
        return readOracleComments(sql);
    }

    /**
     * 按所有者查询 Oracle 字典，直接按列位置汇总，避免为每条注释再分配中间映射。
     * 在此释放结果集与语句，连接由调用方持有。
     *
     * @param sql 固定返回名称及注释两列的查询
     * @param parameters 所有者之后的查询参数，列注释查询还需绑定表名
     * @return 名称与注释的映射
     */
    private Map<String, String> readOracleComments(String sql, String... parameters) {
        Map<String, String> comments = MapUtil.newHashMap();
        try (var statement = connection.prepareStatement(sql)) {
            statement.setString(1, connection.getMetaData().getUserName());
            for (int index = 0; index < parameters.length; index++) {
                statement.setString(index + 2, parameters[index]);
            }
            try (var rows = statement.executeQuery()) {
                while (rows.next()) {
                    String comment = rows.getString(2);
                    comments.put(rows.getString(1), comment == null ? "" : comment);
                }
            }
            return comments;
        } catch (SQLException e) {
            throw JdbcHelper.translateSqlException("readOracleComments", sql, e);
        }
    }

    @Override
    public List<DatabaseColumnMetadata> getColumns(String catLog, String schema, String tableName) {
        CheckUtils.notNull(tableName, "tableName");
        var cacheKeyPrefix = "getColumns-" + tableName;
        String cacheKey = getCacheKeyFromConnection(connection, cacheKeyPrefix);

        return callbackList(() -> getColumnsNoCache(catLog, schema, tableName), cacheKey, DatabaseColumnMetadata.class);
    }

    @Override
    public List<DatabaseColumnMetadata> getColumnsNoCache(String catLog, String schema, String tableName) throws SQLException {
        DatabaseMetaData metaData = this.connection.getMetaData();
        ResultSet tables = metaData.getColumns(catLog, schema, tableName, null);
        try {
            List<Map<String, Object>> handle = JdbcResultUtil.readMaps(tables);
            List<DatabaseColumnMetadata> map = ListTs.map(handle, e -> BeanUtil.mapToBean(e, DatabaseColumnMetadata.class, new CopyOptions(true, true, Set.of(), true, false)));
            map = ListTs.distinct(map, DatabaseColumnMetadata::getColumnName);

            handlerTableMetaFieldData(tableName, map);
            return map;
        } finally {
            JdbcHelper.close(tables);
        }
    }

    private void handlerTableMetaFieldData(String tableName, List<DatabaseColumnMetadata> map) {
        boolean isOracle = DbType.ORACLE.getDb().equals(getDbType());
        if (isOracle) {
            if (StrUtil.isBlank(tableName)) {
                DatabaseColumnMetadata databaseColumnMetadata = ListTs.get(map, 0);
                if (null != databaseColumnMetadata) {
                    tableName = databaseColumnMetadata.getTableName();
                }
            }
            Map<String, String> oracleColumnComments = getOracleColumnComments(tableName);
            for (DatabaseColumnMetadata databaseColumnMetadata : map) {
                String remarks = databaseColumnMetadata.getRemarks();
                String columnName = databaseColumnMetadata.getColumnName();
                if (StrUtil.isNotBlank(columnName) && StrUtil.isBlank(remarks) && isOracle) {
                    databaseColumnMetadata.setRemarks(oracleColumnComments.get(columnName));
                }
            }
        }
    }

    @Override
    public List<DatabaseColumnMetadata> getColumnsNoCacheQuiet(String catLog, String schema, String tableName) {
        try {
            return getColumnsNoCache(catLog, schema, tableName);
        } catch (SQLException e) {
            throw JdbcHelper.translateSqlException("getColumnsNoCacheQuiet", null, e);
        }
    }

    @Override
    public List<PrimaryKeyMetadata> getPrimaryKes(String catLog, String schema, String tableName) {
        CheckUtils.notNull(tableName, "tableName");
        var cacheKeyPrefix = "getPrimaryKes-" + tableName;
        String cacheKey = getCacheKeyFromConnection(connection, cacheKeyPrefix);
        return callbackList(() -> ListTs.distinct(getPrimaryKeysNoCache(catLog, schema, tableName),
                PrimaryKeyMetadata::getColumnName), cacheKey, PrimaryKeyMetadata.class);
    }

    /**
     * 直接从 JDBC 读取主键，DDL 预览和 ORM 元数据缓存共用此方言入口。
     *
     * @param catalog 数据库目录，可为空
     * @param schema 数据库模式，可为空
     * @param tableName 实际表名
     * @return 驱动返回的键列信息
     * @throws SQLException 元数据读取失败
     */
    @Override
    public List<PrimaryKeyMetadata> getPrimaryKeysNoCache(String catalog, String schema, String tableName)
            throws SQLException {
        try (ResultSet keys = connection.getMetaData().getPrimaryKeys(catalog, schema, tableName)) {
            CopyOptions options = new CopyOptions(true, true, Set.of(), true, false);
            return ListTs.map(JdbcResultUtil.readMaps(keys), row -> BeanUtil.mapToBean(row, PrimaryKeyMetadata.class, options));
        }
    }

    @Override
    public List<IndexInfoMetaInfo> getIndexInfos(String catLog, String schema, String tableName) {
        CheckUtils.notNull(tableName, "tableName");
        var cacheKeyPrefix = "getIndexInfos-" + tableName;
        String cacheKey = getCacheKeyFromConnection(connection, cacheKeyPrefix);
        return callbackList(() -> getIndexInfosNoCache(catLog, schema, tableName), cacheKey, IndexInfoMetaInfo.class);
    }

    /**
     * 直接读取 JDBC 索引元数据，不要求驱动计算精确的索引基数。
     *
     * @param catalog 目录，可为空
     * @param schema 模式，可为空
     * @param tableName 实际表名
     * @return 当前全部索引信息
     * @throws SQLException 索引元数据读取失败
     */
    @Override
    public List<IndexInfoMetaInfo> getIndexInfosNoCache(String catalog, String schema, String tableName)
            throws SQLException {
        try (ResultSet indexes = connection.getMetaData().getIndexInfo(catalog, schema, tableName, false, true)) {
            CopyOptions options = new CopyOptions(true, true, Set.of(), true, false);
            return ListTs.map(JdbcResultUtil.readMaps(indexes), row -> BeanUtil.mapToBean(row, IndexInfoMetaInfo.class, options));
        }
    }

    /**
     * 按当前产品列出调用账户可见的目录，排除原方言约定的系统目录。
     * 目录结果沿用连接范围内的元数据缓存，语句和结果集在本次查询中释放。
     *
     * @return 可见目录，未命中时返回空列表
     */
    @Override
    public List<CatalogMetadata> getCataLogs() {
        String cacheKey = getCacheKeyFromConnection(connection, "getCataLogs");
        return callbackList(() -> {
            DbType type = DbType.getDbType(DatabaseVariants.baseType(getDbType()));
            JdbcResultUtil.RowReader<CatalogMetadata> mapper = row -> {
                CatalogMetadata catalog = new CatalogMetadata();
                catalog.setTableCat(row.getString(1));
                return catalog;
            };
            if (type == DbType.ORACLE) {
                return queryOracleUsers(false, null, mapper);
            }
            SQL query = switch (type) {
                case H2 -> new SQL().SELECT("CATALOG_NAME")
                        .FROM("INFORMATION_SCHEMA.INFORMATION_SCHEMA_CATALOG_NAME")
                        .ORDER_BY("CATALOG_NAME");
                case MYSQL -> SQL.of("show databases")
                        .WHERE("`database` not in ('information_schema','performance_schema','mysql','sys')");
                case POSTGRE_SQL -> new SQL().SELECT("datname")
                        .FROM("pg_database")
                        .WHERE("datistemplate = false", "datname not in ('postgres')");
                case SQL_SERVER -> new SQL().SELECT("name")
                        .FROM("sys.databases")
                        .WHERE("name not in ('master','tempdb','model','msdb')");
                case DB2 -> new SQL().SELECT("NAME")
                        .FROM("SYSCAT.DATABASES")
                        .ORDER_BY("NAME");
                default -> throw new SQLException("不支持查询目录的数据库类型 " + type);
            };
            return readDirectory(query, null, mapper);
        }, cacheKey, CatalogMetadata.class);
    }

    /**
     * 按产品原有规则列出模式。作为条件值的目录通过 JDBC 参数绑定，
     * SQL Server 的跨库目录是表名的一部分，单独按方言定界。
     *
     * @param catLog 数据库目录，为空或空串时查询全部可见模式
     * @return 按模式名排序的元数据，未命中时返回空列表
     */
    @Override
    public List<SchemaMetadata> getSchemas(String catLog) {
        String filter = StrUtil.isEmpty(catLog) ? null : catLog;
        /*
         * 未指定目录与名称恰好为 null 的目录必须使用不同的缓存键。
         */
        String cacheKey = getCacheKeyFromConnection(connection,
                catLog == null ? "getSchemas" : "getSchemasBy" + catLog);
        return callbackList(() -> {
            DbType type = DbType.getDbType(DatabaseVariants.baseType(getDbType()));
            boolean returnsCatalog = type == DbType.H2 || type == DbType.POSTGRE_SQL || type == DbType.DB2;
            JdbcResultUtil.RowReader<SchemaMetadata> mapper = row -> {
                SchemaMetadata schema = new SchemaMetadata();
                schema.setSchema(row.getString(1));
                schema.setTableCat(returnsCatalog ? row.getString(2) : catLog);
                return schema;
            };

            SQL query = new SQL();
            switch (type) {
                case MYSQL -> {
                    /*
                     * 在 MySQL 中目录就是模式。明确指定目录时允许按名称查询系统模式。
                     */
                    query.SELECT("SCHEMA_NAME").FROM("INFORMATION_SCHEMA.SCHEMATA")
                            .WHERE(filter == null
                                    ? "SCHEMA_NAME NOT IN ('information_schema', 'mysql', 'performance_schema', 'sys')"
                                    : "SCHEMA_NAME = ?")
                            .ORDER_BY("SCHEMA_NAME");
                }
                case H2, POSTGRE_SQL -> {
                    query.SELECT("SCHEMA_NAME", "CATALOG_NAME").FROM("INFORMATION_SCHEMA.SCHEMATA");
                    if (filter != null) query.WHERE("CATALOG_NAME = ?");
                    if (type == DbType.H2) {
                        query.WHERE("SCHEMA_NAME NOT IN ('INFORMATION_SCHEMA', 'SYSTEM')");
                    } else {
                        query.WHERE("SCHEMA_NAME NOT IN ('information_schema', 'pg_catalog', 'pg_toast')",
                                "SCHEMA_NAME NOT LIKE 'pg_temp_%'", "SCHEMA_NAME NOT LIKE 'pg_toast_temp_%'");
                    }
                    query.ORDER_BY("SCHEMA_NAME");
                }
                case ORACLE -> {
                    return queryOracleUsers(true, filter, mapper);
                }
                case SQL_SERVER -> {
                    String table = filter == null ? "sys.schemas" : forceEscape(filter) + ".sys.schemas";
                    query.SELECT("name").FROM(table)
                            .WHERE("name NOT IN ('sys', 'INFORMATION_SCHEMA')")
                            .ORDER_BY("name");
                    return readDirectory(query, null, mapper);
                }
                case DB2 -> {
                    query.SELECT("SCHEMANAME", "CATALOGNAME").FROM("SYSCAT.SCHEMAS");
                    if (filter != null) query.WHERE("CATALOGNAME = ?");
                    query.WHERE("SCHEMANAME NOT LIKE 'SYS%'", "SCHEMANAME NOT IN ('INFORMATION_SCHEMA')")
                            .ORDER_BY("SCHEMANAME");
                }
                default -> throw new SQLException("不支持查询模式的数据库类型 " + type);
            }
            return readDirectory(query, filter, mapper);
        }, cacheKey, SchemaMetadata.class);
    }

    /**
     * 使用 Oracle 用户视图读取目录和模式。直接执行目标查询，权限不足时回退到可见用户视图，
     * 避免额外的权限探测语句和未归还的结果集。
     *
     * @param excludeSystem 查询模式时排除系统用户，查询目录时保留
     * @param username 需要筛选的用户名，为空时不限制
     * @param mapper 当前元数据类型的行映射
     * @param <T> 目录或模式元数据
     * @return 按用户名排序的元数据
     * @throws SQLException 两个视图均无法读取，保留首次失败原因
     */
    private <T> List<T> queryOracleUsers(boolean excludeSystem, String username, JdbcResultUtil.RowReader<T> mapper)
            throws SQLException {
        SQLException denied = null;
        for (String view : List.of("DBA_USERS", "ALL_USERS")) {
            SQL query = new SQL().SELECT("USERNAME").FROM(view).ORDER_BY("USERNAME");
            if (excludeSystem) {
                query.WHERE("USERNAME NOT IN ('SYS', 'SYSTEM', 'OUTLN', 'SYSMAN', 'DBSNMP', 'APPQOSSYS')");
            }
            if (username != null) query.WHERE("USERNAME = ?");
            try {
                List<T> rows = readDirectory(query, username, mapper);
                if (excludeSystem || !rows.isEmpty()) return rows;
            } catch (SQLException failure) {
                if ("ALL_USERS".equals(view)) {
                    if (denied != null && denied != failure) failure.addSuppressed(denied);
                    throw failure;
                }
                denied = failure;
            }
        }
        return ListTs.newList();
    }

    /**
     * 读取目录或模式，按固定的投影顺序直接映射每行，避免中间映射表。
     * 无论绑定、执行或映射是否成功，语句和结果集由本方法释放，连接交由外层回调管理。
     *
     * @param query 已按产品构造的元数据查询
     * @param filter 非空时绑定至唯一的等值条件，空值表示语句不含参数
     * @param mapper 与查询列顺序对应的行映射
     * @param <T> 当前元数据类型
     * @return 按查询顺序排列的元数据
     * @throws SQLException 绑定、执行或读取结果失败
     */
    private <T> List<T> readDirectory(SQL query, String filter, JdbcResultUtil.RowReader<T> mapper)
            throws SQLException {
        try (var statement = connection.prepareStatement(query.toString())) {
            if (filter != null) statement.setString(1, filter);
            try (var rows = statement.executeQuery()) {
                return JdbcResultUtil.readRows(rows, mapper);
            }
        }
    }

    private <R> List<R> callbackList(OpCallBackList<R> consumer, Object cacheKey, Class<R> zclass) {
        if (null != cacheKey && zclass != null) {
            Object o = dynamicColumnCache.get(cacheKey);
            if (ObjectUtil.isNotEmpty(o)) {
                return Convert.toList(zclass, o);
            }
        }
        try {
            check();
            List<R> r = consumer.get();
            if (ObjectUtil.isNotEmpty(r) && ObjectUtil.isNotEmpty(cacheKey)) {
                dynamicColumnCache.put(cacheKey, r);
            }
            return r;
        } catch (SQLException sqlException) {
            throw JdbcHelper.translateSqlException("Opmeta callback " + cacheKey, null, sqlException);
        } finally {
            if (isCloseConnection) {
                // clear resource
                JdbcHelper.close(connection);
            }
        }
    }

    private <R> R callback(OpCallBack<R> consumer, Object cacheKey, Class<R> zclass) {
        if (null != cacheKey && zclass != null) {
            Object o = dynamicColumnCache.get(cacheKey);
            if (ObjectUtil.isNotEmpty(o)) {
                return Convert.convert(zclass, o);
            }
        }
        try {
            check();
            R r = consumer.get();
            if (ObjectUtil.isNotEmpty(r) && ObjectUtil.isNotEmpty(cacheKey)) {
                dynamicColumnCache.put(cacheKey, r);
            }
            return r;
        } catch (SQLException sqlException) {
            throw JdbcHelper.translateSqlException("Opmeta callback " + cacheKey, null, sqlException);
        } finally {
            if (isCloseConnection) {
                // clear resource
                JdbcHelper.close(connection);
            }
        }
    }

    @FunctionalInterface
    private interface OpCallBack<R> {

        R get() throws SQLException;
    }

    @FunctionalInterface
    private interface OpCallBackList<R> {

        List<R> get() throws SQLException;
    }

    /**
     * 校验字符是否为英文字母（大写或小写）
     *
     * @param c 要校验的字符
     * @return 如果是英文字母返回 true，否则返回 false
     */
    public boolean isEnglishLetter(char c) {
        // 检查是否是大写字母 (A-Z) 或小写字母 (a-z)
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }

    public boolean containUpper(String name) {
        char[] charArray = name.toCharArray();
        for (char c : charArray) {
            if (isEnglishLetter(c) && StrUtil.isUpperCase(String.valueOf(c))) {
                return true;
            }
        }
        return false;
    }

    public boolean containLower(String name) {
        char[] charArray = name.toCharArray();
        for (char c : charArray) {
            if (isEnglishLetter(c) && StrUtil.isLowerCase(String.valueOf(c))) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String escape(String name) {
        String databaseType = DatabaseVariants.baseType(getDbType());
        lbk:
        {
            // 先大概检查一下肯定需要转义的名称 不考虑数据库保留字
            // 如果强制转义那么也跳过
            if (DBFieldEscapeChecker.needEscape(name)) {
                break lbk;
            }
            // 这些数据库 只转义该转义的 其他不转义
            if (DbType.ORACLE.getDb().equals(databaseType) && !containLower(name)) {
                if (!ListTs.equalIgnoreCase(ORACLE_ESCAPE, name)) {
                    return name;
                }
            } else if (DbType.POSTGRE_SQL.getDb().equals(databaseType) && !containUpper(name)) {
                if (!ListTs.equalIgnoreCase(PG_ESCAPE, name)) {
                    return name;
                }
            } else if (DbType.MYSQL.getDb().equals(databaseType)) {
                if (!ListTs.equalIgnoreCase(MYSQL_ESCAPE, name)) {
                    return name;
                }
            } else if (DbType.H2.getDb().equals(databaseType) && !containLower(name)) {
                if (!ListTs.equalIgnoreCase(H2_ESCAPE, name)) {
                    return name;
                }
            } else if (DbType.SQL_SERVER.getDb().equals(databaseType)) {
                if (!ListTs.equalIgnoreCase(MSSQL_ESCAPE, name)) {
                    return name;
                }
            }else if (DbType.DB2.getDb().equals(databaseType) && !containLower(name)) {
                if (!ListTs.equalIgnoreCase(DB2_ESCAPE, name)) {
                    return name;
                }
            }
        }
        Wrapper wrapper = dbVsWrapper.getOrDefault(databaseType, new Wrapper());

        return wrapper.wrap(name);
    }

    @Override
    public String splitEscape(String name, String comma) {
        if (StrUtil.isBlank(name) || StrUtil.isBlank(comma)) return name;
        String s = StrUtil.escapeRegex(comma);
        String[] split = name.split(s);
        List<String> list = ListTs.asList(split);
        return list.stream().map(this::escape).collect(Collectors.joining(comma));
    }

    @Override
    public String forceEscape(String name) {
        if (StrUtil.isBlank(name)) return name;
        return dbVsWrapper.getOrDefault(DatabaseVariants.baseType(getDbType()), new Wrapper()).wrap(name);
    }

    @Override
    public String unescape(String name) {
        Wrapper orDefault = dbVsWrapper.getOrDefault(DatabaseVariants.baseType(getDbType()), new Wrapper());
        try {
            char preWrapQuote = orDefault.getPreWrapQuote();
            char sufWrapQuote = orDefault.getSufWrapQuote();
            return StrUtil.unWrap(name, preWrapQuote, sufWrapQuote);
        } catch (Exception ignored) {
        }
        return name;
    }

    @Override
    public String splitUnescape(String name, String comma) {
        if (StrUtil.isBlank(name) || StrUtil.isBlank(comma)) return name;
        String s = StrUtil.escapeRegex(comma);
        String[] split = name.split(s);
        List<String> list = ListTs.asList(split);
        return list.stream().map(this::unescape).collect(Collectors.joining(comma));
    }

    // --------------------------------------------------------------------------------------------------------------------------------------------------


    public String transferTemplate(Map<String, Object> params, String template) {
        if (StrUtil.isEmpty(template) || ListTs.isEmpty(params)) return "";
        for (String s : params.keySet()) {
            Object o = params.get(s);
            if (o != null) {
                template = template.replaceAll("\\[" + s + "]", o.toString());
            }
        }
        String result = template.replaceAll("\\[.*?]", " ");
        return result.replaceAll("\\s+", " ");
    }


    public String getJdbcBatchUpdateSqlTemplate() {
        // "update [TABLE_NAME] set [VALUES] where [WHERE]"
        return "update [TABLE_NAME] set [VALUES] where [WHERE]";
    }

    public String getJdbcDeleteSqlTemplate() {
        // "update [TABLE_NAME] set [VALUES] where [WHERE]"
        return "delete from [TABLE_NAME] where [WHERE]";
    }

    public String transferJdbcBatchUpdate(Map<String, Object> params) {
        return transferTemplate(params, getJdbcBatchUpdateSqlTemplate());
    }

    public String transferJdbcDelete(Map<String, Object> params) {
        return transferTemplate(params, getJdbcDeleteSqlTemplate());
    }

    public String getJdbcBatchInsertSqlTemplate() {
        return "insert into [TABLE_NAME] [COLUMNS] values [VALUES]";
    }

    public String transferJdbcBatch(Map<String, Object> params) {
        return transferTemplate(params, getJdbcBatchInsertSqlTemplate());
    }
}
