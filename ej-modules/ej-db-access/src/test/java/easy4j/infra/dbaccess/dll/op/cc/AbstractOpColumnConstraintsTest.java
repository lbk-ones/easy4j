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
package easy4j.infra.dbaccess.dll.op.cc;

import easy4j.infra.common.enums.DbType;
import easy4j.infra.dbaccess.dll.DDLFieldInfo;
import easy4j.infra.dbaccess.dll.op.DdlTestContexts;
import easy4j.infra.dbaccess.dll.op.OpContext;
import easy4j.infra.dbaccess.dll.op.OpSelector;
import easy4j.infra.dbaccess.dll.op.api.OpColumnConstraints;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Date;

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
