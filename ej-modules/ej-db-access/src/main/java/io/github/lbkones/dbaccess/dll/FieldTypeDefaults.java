package io.github.lbkones.dbaccess.dll;

/**
 * 集中维护自动建表时缺省的列长、数值精度和时间精度。
 * 字段显式参数优先，方言自身的长度上限仍由对应的列约束实现处理。
 */
public final class FieldTypeDefaults {

    /*
     * 字符和二进制列分别以字符数和字节数计，位串按位计。
     */
    public static final int LENGTH = 255;
    public static final int BIT_LENGTH = 1;

    /*
     * 定点数的总位数和小数位数，以及 Db2 十进制浮点数的有效位数。
     */
    public static final int PRECISION = 6;
    public static final int SCALE = 4;
    public static final int DB2_DECFLOAT = 34;

    /*
     * 显式声明浮点总位数而未指定小数位时，沿用原有的零小数位。
     */
    public static final int FLOAT_SCALE = 0;

    /*
     * SQL Server 按二进制位指定浮点精度，时间参数按小数秒位数指定。
     */
    public static final int SQL_SERVER_FLOAT = 53;
    public static final int SQL_SERVER_DATETIME = 3;
    public static final int SQL_SERVER_TIME = 0;

    /**
     * 仅提供编译期常量。
     */
    private FieldTypeDefaults() {
    }
}
