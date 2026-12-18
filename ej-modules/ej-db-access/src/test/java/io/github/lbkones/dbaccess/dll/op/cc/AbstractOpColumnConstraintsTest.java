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
package io.github.lbkones.dbaccess.dll.op.cc;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.op.DdlTestContexts;
import io.github.lbkones.dbaccess.dll.op.OpContext;
import io.github.lbkones.dbaccess.dll.op.OpSelector;
import io.github.lbkones.dbaccess.dll.op.api.OpColumnConstraints;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 使用模拟方言上下文检查不同数据库如何生成字段类型和列约束。
 */
class AbstractOpColumnConstraintsTest {

    /**
     * 检查 Oracle 方言在数值、日期和字符串列上生成的类型及约束。
     */
    @Test
    void getColumnConstraintsTestOracle() {
        OpContext opContext = DdlTestContexts.forDialect(DbType.ORACLE, "Oracle");
        OpColumnConstraints opColumnConstraints = OpSelector.selectOpCC(opContext);

        DDLFieldInfo ddlFieldInfo = new DDLFieldInfo()
                .setName("testId")
                .setFieldClass(int.class)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setDef("23")
                .setNotNull(true);
        System.out.println(opColumnConstraints.getCreateColumnSql(ddlFieldInfo));

        /*
         * 检查日期字段的定义。
         */
        DDLFieldInfo ddlFieldInfo2 = new DDLFieldInfo();
        ddlFieldInfo2.setName("testDate");
        ddlFieldInfo2.setFieldClass(Date.class);
        ddlFieldInfo2.setAutoIncrement(true);
        ddlFieldInfo2.setStartWith(1000);
        ddlFieldInfo2.setIncrement(0);
        ddlFieldInfo2.setDef("23");
        ddlFieldInfo2.setDefTime(true);
        ddlFieldInfo2.setNotNull(true);
        System.out.println(opColumnConstraints.getCreateColumnSql(ddlFieldInfo2));

        /*
         * 检查日期时间字段的定义。
         */
        DDLFieldInfo ddlFieldInfo21 = new DDLFieldInfo()
                .setName("testDate2")
                .setFieldClass(LocalDateTime.class)
                .setDataLength(30)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setDef("test-varchar2")
                .setNotNull(true);
        System.out.println(opColumnConstraints.getCreateColumnSql(ddlFieldInfo21));

        /*
         * 检查可变长度字符串字段的定义。
         */
        DDLFieldInfo ddlFieldInfo3 = new DDLFieldInfo()
                .setName("testVarchar2")
                .setFieldClass(String.class)
                .setDataLength(30)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setDef("test-varchar2")
                .setNotNull(true);
        System.out.println(opColumnConstraints.getCreateColumnSql(ddlFieldInfo3));


        /*
         * 检查长整数主键字段的定义。
         */
        DDLFieldInfo ddlFieldInfo4 = new DDLFieldInfo()
                .setName("testLong1")
                .setFieldClass(long.class)
                .setDataLength(30)
                .setDef("test-varchar2")
                .setNotNull(true);
        System.out.println(opColumnConstraints.getCreateColumnSql(ddlFieldInfo4));

    }


    /**
     * 检查 MySQL 方言在数值、日期、字符串、大对象及 JSON 列上生成的 SQL。
     */
    @Test
    void getColumnConstraintsTestMysql() {
        OpContext opContext = DdlTestContexts.forDialect(DbType.MYSQL, "MySQL");
        OpColumnConstraints opColumnConstraints = OpSelector.selectOpCC(opContext);

        DDLFieldInfo ddlFieldInfo = new DDLFieldInfo()
                .setName("testId")
                .setComment("测试ID")
                .setFieldClass(int.class)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setDef("23")
                .setNotNull(true);
        System.out.println(opColumnConstraints.getCreateColumnSql(ddlFieldInfo));

        /*
         * 检查日期字段的定义。
         */
        DDLFieldInfo ddlFieldInfo2 = new DDLFieldInfo();
        ddlFieldInfo2.setName("testDate");
        ddlFieldInfo2.setComment("测试时间");
        ddlFieldInfo2.setFieldClass(Date.class);
        ddlFieldInfo2.setAutoIncrement(true);
        ddlFieldInfo2.setStartWith(1000);
        ddlFieldInfo2.setIncrement(0);
        ddlFieldInfo2.setDef("23");
        ddlFieldInfo2.setDefTime(true);
        ddlFieldInfo2.setNotNull(true);
        System.out.println(opColumnConstraints.getCreateColumnSql(ddlFieldInfo2));

        /*
         * 检查日期时间字段的定义。
         */
        DDLFieldInfo ddlFieldInfo21 = new DDLFieldInfo()
                .setName("testDate2")
                .setFieldClass(LocalDateTime.class)
                .setDataLength(30)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setDef("test-varchar2")
                .setNotNull(true);
        System.out.println(opColumnConstraints.getCreateColumnSql(ddlFieldInfo21));

        /*
         * 检查可变长度字符串字段的定义。
         */
        DDLFieldInfo ddlFieldInfo3 = new DDLFieldInfo()
                .setName("testVarchar2")
                .setComment("测试varchar2")
                .setFieldClass(String.class)
                .setDataLength(30)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setDef("test-varchar2")
                .setNotNull(true);
        System.out.println(opColumnConstraints.getCreateColumnSql(ddlFieldInfo3));


        /*
         * 检查长整数主键字段的定义。
         */
        DDLFieldInfo ddlFieldInfo4 = new DDLFieldInfo()
                .setName("testLong1")
                .setFieldClass(long.class)
                .setDataLength(30)
                .setDef("test-varchar2")
                .setNotNull(true);
        System.out.println(opColumnConstraints.getCreateColumnSql(ddlFieldInfo4));

        /*
         * 检查大对象列的类型和约束。
         */
        DDLFieldInfo ddlFieldInfo5 = new DDLFieldInfo()
                .setName("testLob1")
                .setFieldClass(String.class)
                .setLob(true)
                .setDataLength(30)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setDef("test-varchar2")
                .setNotNull(true);
        System.out.println(opColumnConstraints.getCreateColumnSql(ddlFieldInfo5));


        /*
         * 检查 JSON 列的类型和默认值处理。
         */
        DDLFieldInfo ddlFieldInfo6 = new DDLFieldInfo()
                .setName("testLob1")
                .setFieldClass(String.class)
                .setJson(true)
                .setDataLength(30)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setDef("{\"na\":\"1\"}")
                .setNotNull(true);
        System.out.println(opColumnConstraints.getCreateColumnSql(ddlFieldInfo6));

    }


    /**
     * 复现 RPC 监控实体直接使用 Double 字段建表的场景，验证 MySQL 能省略浮点列的位数和小数位。
     * 同时检查单精度和无符号类型，以及显式声明位数和小数位的写法。
     */
    @Test
    void mysqlFloatingPointTypesAllowOmittingLengthAndScale() {
        OpContext opContext = DdlTestContexts.forDialect(DbType.MYSQL, "MySQL");
        OpColumnConstraints columns = OpSelector.selectOpCC(opContext);

        DDLFieldInfo doubleColumn = new DDLFieldInfo().setFieldClass(Double.class);
        DDLFieldInfo floatColumn = new DDLFieldInfo().setFieldClass(float.class);
        assertEquals("DOUBLE", columns.getDataType(doubleColumn));
        assertEquals("FLOAT", columns.getDataType(floatColumn));
        assertEquals("DOUBLE UNSIGNED", columns.getDataType(doubleColumn.setDataType("DOUBLE UNSIGNED")));
        assertEquals("FLOAT UNSIGNED", columns.getDataType(floatColumn.setDataType("FLOAT UNSIGNED")));

        doubleColumn.setDataType("DOUBLE").setDataLength(12).setDataDecimal(4);
        floatColumn.setDataLength(7).setDataDecimal(2);
        assertEquals("DOUBLE(12,4)", columns.getDataType(doubleColumn));
        assertEquals("FLOAT(7,2) UNSIGNED", columns.getDataType(floatColumn));
    }

    /**
     * 检查 PostgreSQL 方言在数值、日期、字符串、大对象及 JSON 列上生成的 SQL。
     */
    @Test
    void getColumnConstraintsTestPg() {
        OpContext opContext = DdlTestContexts.forDialect(DbType.POSTGRE_SQL, "PostgreSQL");
        OpColumnConstraints opColumnConstraints = OpSelector.selectOpCC(opContext);

        DDLFieldInfo ddlFieldInfo = new DDLFieldInfo()
                .setName("testId")
                .setComment("测试ID")
                .setFieldClass(int.class)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setDef("23")
                .setNotNull(true);
        System.out.println(opColumnConstraints.getCreateColumnSql(ddlFieldInfo));

        /*
         * 检查日期字段的定义。
         */
        DDLFieldInfo ddlFieldInfo2 = new DDLFieldInfo();
        ddlFieldInfo2.setName("testDate");
        ddlFieldInfo2.setComment("测试时间");
        ddlFieldInfo2.setFieldClass(Date.class);
        ddlFieldInfo2.setAutoIncrement(true);
        ddlFieldInfo2.setStartWith(1000);
        ddlFieldInfo2.setIncrement(0);
        ddlFieldInfo2.setDef("23");
        ddlFieldInfo2.setDefTime(true);
        ddlFieldInfo2.setNotNull(true);
        System.out.println(opColumnConstraints.getCreateColumnSql(ddlFieldInfo2));

        /*
         * 检查日期时间字段的定义。
         */
        DDLFieldInfo ddlFieldInfo21 = new DDLFieldInfo()
                .setName("testDate2")
                .setFieldClass(LocalDateTime.class)
                .setDataLength(30)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setDef("test-varchar2")
                .setNotNull(true);
        System.out.println(opColumnConstraints.getCreateColumnSql(ddlFieldInfo21));

        /*
         * 检查可变长度字符串字段的定义。
         */
        DDLFieldInfo ddlFieldInfo3 = new DDLFieldInfo()
                .setName("testVarchar2")
                .setComment("测试varchar2")
                .setFieldClass(String.class)
                .setDataLength(30)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setDef("test-varchar2")
                .setNotNull(true);
        System.out.println(opColumnConstraints.getCreateColumnSql(ddlFieldInfo3));


        /*
         * 检查长整数主键字段的定义。
         */
        DDLFieldInfo ddlFieldInfo4 = new DDLFieldInfo()
                .setName("testLong1")
                .setFieldClass(long.class)
                .setDataLength(30)
                .setDef("test-varchar2")
                .setNotNull(true);
        System.out.println(opColumnConstraints.getCreateColumnSql(ddlFieldInfo4));

        /*
         * 检查大对象列的类型和约束。
         */
        DDLFieldInfo ddlFieldInfo5 = new DDLFieldInfo()
                .setName("testLob1")
                .setFieldClass(String.class)
                .setLob(true)
                .setDataLength(30)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setDef("test-varchar2")
                .setNotNull(true);
        System.out.println(opColumnConstraints.getCreateColumnSql(ddlFieldInfo5));


        /*
         * 检查 JSON 列的类型和默认值处理。
         */
        DDLFieldInfo ddlFieldInfo6 = new DDLFieldInfo()
                .setName("testLob1")
                .setFieldClass(String.class)
                .setJson(true)
                .setDataLength(30)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setDef("{\"na\":\"1\"}")
                .setNotNull(true);
        System.out.println(opColumnConstraints.getCreateColumnSql(ddlFieldInfo6));

    }
}
