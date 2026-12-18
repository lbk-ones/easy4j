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
package io.github.lbkones.dbaccess.dll.op.ct;

import io.github.lbkones.pure.jdbc.DbType;
import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.dbaccess.dll.DDLFieldInfo;
import io.github.lbkones.dbaccess.dll.DDLTableInfo;
import io.github.lbkones.dbaccess.dll.op.DdlTestContexts;
import io.github.lbkones.dbaccess.dll.op.OpContext;
import io.github.lbkones.dbaccess.dll.op.OpSelector;
import io.github.lbkones.dbaccess.dll.op.api.OpDdlCreateTable;
import io.github.lbkones.dbaccess.orm.conditions.Where;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;

/**
 * 使用统一字段样本检查各数据库方言生成的建表及注释语句。
 */
class OpDdlCreateTableTest {

    /**
     * 构造覆盖常用数字、字符串、时间及约束组合的表字段样本。
     *
     * @return 可按各方言测试需要调整的字段列表
     */
    public List<DDLFieldInfo> getDdlFieldInfoList(){
        List<DDLFieldInfo> objects = ListTs.newList();
        objects.add(new DDLFieldInfo()
                .setName("testId")
                .setFieldClass(int.class)
                .setPrimary(true)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setComment("测试主键")
                .setDef("23")
                .setNotNull(true)
        );
        objects.add(new DDLFieldInfo()
                .setName("testDate2")
                .setFieldClass(Date.class)
                .setDataLength(30)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setComment("测试Date")
                .setDef("test-varchar2")
                .setNotNull(true));
        objects.add(new DDLFieldInfo()
                .setName("testDate3")
                .setFieldClass(LocalDateTime.class)
                .setDataLength(30)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setComment("测试LocalDateTime")
                .setDef("test-varchar2")
                .setNotNull(false));
        objects.add(new DDLFieldInfo()
                .setName("backField01")
                .setFieldClass(byte.class)
                .setDataLength(30)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setComment("测试byte")
                .setDef("test-varchar2")
                .setNotNull(false));
        objects.add(new DDLFieldInfo()
                .setName("backField02")
                .setFieldClass(short.class)
                .setDataLength(30)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setComment("测试short")
                .setDef("test-varchar2")
                .setNotNull(false));
        objects.add(new DDLFieldInfo()
                .setName("backField03")
                .setFieldClass(int.class)
                .setDataLength(30)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setComment("测试int")
                .setDef("test-varchar2")
                .setNotNull(false));
        objects.add(new DDLFieldInfo()
                .setName("backField04")
                .setFieldClass(long.class)
                .setDataLength(30)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setComment("测试long")
                .setDef("test-varchar2")
                .setNotNull(false));
        objects.add(new DDLFieldInfo()
                .setName("backField05")
                .setFieldClass(float.class)
                .setDataLength(30)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setComment("测试float")
                .setDef("test-varchar2")
                .setNotNull(false));
        objects.add(new DDLFieldInfo()
                .setName("backField06")
                .setFieldClass(double.class)
                .setDataLength(30)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setComment("测试double")
                .setDef("test-varchar2")
                .setNotNull(false));
        objects.add(new DDLFieldInfo()
                .setName("backField07")
                .setFieldClass(String.class)
                .setDataLength(30)
                .setJson(true)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setComment("测试json")
                .setDef("test-varchar2")
                .setNotNull(false));
        objects.add(new DDLFieldInfo()
                .setName("backField08")
                .setFieldClass(String.class)
                .setDataLength(30)
                .setLob(true)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setComment("测试lob")
                .setDef("test-varchar2")
                .setNotNull(false));
        objects.add(new DDLFieldInfo()
                .setName("backField09")
                .setFieldClass(String.class)
                .setUnique(true)
                .setDataLength(30)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setComment("测试unique")
                .setDef("test-varchar2")
                .setNotNull(false));

        objects.add(new DDLFieldInfo()
                .setName("backField10")
                .setFieldClass(String.class)
                .setCheck(Where.get("backField10", "in" ,"('0','1')"))
                .setDataLength(30)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setComment("测试check")
                .setDef("test-varchar2")
                .setNotNull(false));
        objects.add(new DDLFieldInfo()
                .setName("backField11")
                .setFieldClass(int.class)
                .setDataLength(30)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setComment("测试generate always as1")
                .setDef("test-varchar2")
                .setNotNull(false));
        objects.add(new DDLFieldInfo()
                .setName("backField12")
                .setFieldClass(int.class)
                .setDataLength(30)
                .setGeneratedAlwaysAs(Where.get("backField11", "*", "2"))
                .setGeneratedAlwaysAsNotNull(true)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setComment("测试generate always as1")
                .setDef("test-varchar2")
                .setNotNull(false));
        objects.add(new DDLFieldInfo()
                .setName("backField13")
                .setFieldClass(int.class)
                .setDataLength(30)
                .setGeneratedAlwaysAs(Where.get("backField11", "*", "3"))
                .setGeneratedAlwaysAsNotNull(false)
                .setAutoIncrement(true)
                .setStartWith(1000)
                .setIncrement(0)
                .setComment("测试generate always as2")
                .setDef("test-varchar2")
                .setNotNull(false));
        return objects;
    }

    /**
     * 使用 MySQL 的模拟 JDBC 元数据生成包含列类型和表属性的建表 SQL。
     */
    @Test
    void getCreateTableDDLMysql() {

        OpContext opContext = DdlTestContexts.forDialect(DbType.MYSQL, "MySQL");
        DDLTableInfo ddlTableInfo = new DDLTableInfo();
        ddlTableInfo.setTableName("test_table_name");
        ddlTableInfo.setComment("测试MYSQL的表");
        ddlTableInfo.setIfNotExists(true);
        ddlTableInfo.setSchema("");
        List<DDLFieldInfo> ddlFieldInfoList = getDdlFieldInfoList();
        ddlFieldInfoList.stream().filter(field -> field.getFieldClass() == byte.class)
                .forEach(field -> field.setDataType("TINYINT"));
        ddlTableInfo.setFieldInfoList(ddlFieldInfoList);
        opContext.setDdlTableInfo(ddlTableInfo);
        OpDdlCreateTable opColumnConstraints = OpSelector.selectOpCreateTable(opContext);
        String createTableDDL = opColumnConstraints.getCreateTableDDL();
        System.out.println(createTableDDL);
        List<String> createTableComments = opColumnConstraints.getCreateTableComments();
        System.out.println(ListTs.join(";\n", createTableComments));
    }

    /**
     * 使用 Oracle 的模拟 JDBC 元数据和字段版本配置生成建表及注释 SQL。
     */
    @Test
    void getCreateTableDDLOracle() {

        OpContext opContext = DdlTestContexts.forDialect(DbType.ORACLE, "Oracle");
        DDLTableInfo ddlTableInfo = new DDLTableInfo();
        ddlTableInfo.setTableName("test_table_name");
        ddlTableInfo.setComment("测试ORACLE的表");
        ddlTableInfo.setSchema("");
        List<DDLFieldInfo> ddlFieldInfoList = getDdlFieldInfoList();
        ddlFieldInfoList.forEach(field -> field.setDbVersion(opContext.getDbVersion()));
        ddlTableInfo.setFieldInfoList(ddlFieldInfoList);
        opContext.setDdlTableInfo(ddlTableInfo);
        OpDdlCreateTable opColumnConstraints = OpSelector.selectOpCreateTable(opContext);
        String createTableDDL = opColumnConstraints.getCreateTableDDL();
        System.out.println(createTableDDL);
        List<String> createTableComments = opColumnConstraints.getCreateTableComments();
        System.out.println(ListTs.join(";\n", createTableComments));
    }
    /**
     * 使用 PostgreSQL 的模拟 JDBC 元数据生成建表及注释 SQL。
     */
    @Test
    void getCreateTableDDLPG() {

        OpContext opContext = DdlTestContexts.forDialect(DbType.POSTGRE_SQL, "PostgreSQL");
        DDLTableInfo ddlTableInfo = new DDLTableInfo();
        ddlTableInfo.setTableName("test_table_name");
        ddlTableInfo.setComment("测试PG的表");
        ddlTableInfo.setSchema("");
        List<DDLFieldInfo> ddlFieldInfoList = getDdlFieldInfoList();
        ddlTableInfo.setFieldInfoList(ddlFieldInfoList);
        opContext.setDdlTableInfo(ddlTableInfo);
        OpDdlCreateTable opColumnConstraints = OpSelector.selectOpCreateTable(opContext);
        String createTableDDL = opColumnConstraints.getCreateTableDDL();
        System.out.println(createTableDDL);
        List<String> createTableComments = opColumnConstraints.getCreateTableComments();
        System.out.println(ListTs.join(";\n", createTableComments));
    }

    /**
     * 保留已有的空测试方法。
     */
    @Test
    void test222(){

    }
}
