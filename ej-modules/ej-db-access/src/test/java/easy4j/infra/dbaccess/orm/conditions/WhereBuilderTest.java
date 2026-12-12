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
package easy4j.infra.dbaccess.orm.conditions;

import com.fasterxml.jackson.core.type.TypeReference;
import io.github.lbkones.pure.collection.ListTs;
import easy4j.infra.common.utils.SqlType;
import easy4j.infra.common.utils.json.JacksonUtil;

import easy4j.infra.dbaccess.TempDataSource;
import easy4j.infra.dbaccess.dialect.Dialect;
import easy4j.infra.dbaccess.domain.SysLogRecord;
import easy4j.infra.dbaccess.orm.*;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

//@Easy4JStarterTest(
//        serverPort = 9091,
//        serverName = "test-sqlbuilder"
//)
//@SpringBootTest(classes = SqlBuilderTest.class)
public class WhereBuilderTest {

    /**
     * 原生条件中多个别名以及小数点均属于表达式，不能当成单个列名拆分。
     * 同时验证用户值继续作为参数传递。
     */
    @Test
    void preservesQualifiedJoinPredicates() {
        String expression = "r.role_code = u.role_code and r.amount > 0.5 and u.user_id = ?";
        var condition = new Condition(expression, CompareOperator.UNKNOW, 42L);
        var parameters = new ArrayList<Object>();
        assertEquals(expression, condition.getSqlSegment(parameters, new RuntimeContext<>()));
        assertEquals(List.of(42L), parameters);
    }


    public DataSource getH2DataSource() {
        String jdbcUrl = "jdbc:h2:mem:testdb";
        String driverClassNameByUrl = SqlType.getDriverClassNameByUrl(jdbcUrl);
        return new TempDataSource(driverClassNameByUrl, jdbcUrl, "sa", "");
    }

    @Test
    void lambdaColumnsProduceTheSameQueryAndUpdateAsStringColumns() {
        AccessConfig config = new AccessConfig();
        config.setDataSource(getH2DataSource());
        RuntimeContext<SysLogRecord> context = new AccessUtils(config).toContext(new Access<SysLogRecord>()
                .setClazz(SysLogRecord.class).setOperateType(OperateType.SELECT));

        IFWhereBuild<SysLogRecord> query = FWhereBuild.get(SysLogRecord.class)
                .eq(SysLogRecord::getStatus, "OK")
                .select(SysLogRecord::getTag, SysLogRecord::getCreateDate, SysLogRecord::getId)
                .groupBy(true, SysLogRecord::getTag, SysLogRecord::getCreateDate, SysLogRecord::getId)
                .asc(false, SysLogRecord::getId)
                .desc(SysLogRecord::getCreateDate, SysLogRecord::getId);
        IWhereBuild stringQuery = WhereBuild.get().eq("status", "OK")
                .select("tag", "createDate", "id").groupBy("tag", "createDate", "id").desc("createDate", "id");
        List<Object> queryArgs = new ArrayList<>();
        assertEquals(stringQuery.buildQuery(new ArrayList<>(), context, false),
                query.buildQuery(queryArgs, context, false));
        assertEquals(List.of("OK"), queryArgs);
        assertEquals(List.of("tag", "createDate", "id"),
                query.getSelectFields().stream().map(Condition::getColumn).toList());

        IFUpdateBuild<SysLogRecord> update = FUpdateBuild.get(SysLogRecord.class)
                .set(true, SysLogRecord::getStatus, "DONE")
                .eq(SysLogRecord::getId, "log-id")
                .select(false, SysLogRecord::getId)
                .asc(true, SysLogRecord::getCreateDate, SysLogRecord::getId);
        IUpdateBuild stringUpdate = UpdateBuild.get().set(true, "status", "DONE")
                .eq("id", "log-id").asc("createDate", "id");
        List<Object> updateArgs = new ArrayList<>();
        assertEquals(stringUpdate.buildUpdate(new ArrayList<>(), context), update.buildUpdate(updateArgs, context));
        assertEquals(stringUpdate.buildQuery(new ArrayList<>(), context, false),
                update.buildQuery(updateArgs, context, false));
        assertEquals(List.of("DONE", "log-id"), updateArgs);
        assertEquals(List.of(), update.getSelectFields());
    }

    @Test
    void buildQuery() {
        IFWhereBuild<SysLogRecord> fSqlBuilder = FWhereBuild.get(SysLogRecord.class);
        ArrayList<Object> objects = new ArrayList<>();
        Access<SysLogRecord> tAccess = new Access<SysLogRecord>()
                .setClazz(SysLogRecord.class)
                .setOperateType(OperateType.SELECT);
        AccessConfig accessConfig = new AccessConfig();
        accessConfig.setDataSource(getH2DataSource());
        AccessUtils accessUtils = new AccessUtils(accessConfig);
        RuntimeContext<SysLogRecord> context = accessUtils.toContext(tAccess);
        Dialect dialect = context.getDialect();
        String build = fSqlBuilder.eq(SysLogRecord::getParams, "test")
                .buildQuery(objects,context,false);
        assertEquals(dialect.escape("PARAMS")+" = ?",build);


        fSqlBuilder.clear();
        List<Object> argList = ListTs.newArrayList();
        // 示例 1：简单条件
        IWhereBuild whereBuild = WhereBuild.get()
                .select("groupArg1", "groupArg2")
                .eq("age", 30)
                .and(e2 -> e2
                        .eq("gender", "F")
                        .or((e) -> e.eq("department", "IT")
                                .eq("department","NT")
                                .ne("salary", 5000)
                        )
                ).or(
                        e -> e
                                .gt("create_date", new Date()).isNotNull("ord_class")
                ).inArray("order_no", "1234151", "2151251651")
                .asc("ageMax", "xx")
                .desc("xxx")
                .groupBy("groupArg1", "groupArg2");
        String build1 = whereBuild.buildQuery(argList, context, false);
        System.out.println("build1-->"+build1);
        String json = JacksonUtil.toJson(whereBuild);
        System.out.println("JSON-->"+ json);

        FWhereBuild<SysLogRecord> object = JacksonUtil.toObject(json, new TypeReference<FWhereBuild<SysLogRecord>>() {
        });


        String condition1 = object.buildQuery(argList,context,false);

        System.out.println("条件 1: " + condition1);
        System.out.println("值 1: " + JacksonUtil.toJson(argList));
        argList.clear();
        //assertEquals("age = ? AND order_no IN (?, ?) AND (gender = ? AND (department = ? OR salary != ?)) AND (create_date > ? OR ord_class IS NOT NULL) GROUP BY group_arg1, group_arg2 ORDER BY age_max ASC, xx ASC, xxx DESC", condition1);
        // 输出: age = 30 AND (gender = 'F' OR (department = 'IT' AND salary != 5000))

        fSqlBuilder.clear();
        // 示例 2：复杂条件
        String condition2 = WhereBuild.get()
                .withLogicOperator(LogicOperator.OR)
                .like("name", "A%")
                .inArray("department", "IT", "HR")
                .between("salary", 3000, 5000)
                .not(e1 -> e1
                        .isNull("email")
                        .or(e2 -> e2
                                .eq("status", "INACTIVE")
                        )
                ).buildQuery(argList,context,false);
        //assertEquals("name LIKE ? OR department IN (?, ?) OR salary BETWEEN ? AND ? OR NOT (email IS NULL OR (status = ?))", condition2);
        System.out.println("条件 2: " + condition2);
        System.out.println("值 2: " + JacksonUtil.toJson(argList));
        // 输出: name LIKE 'A%' OR department IN ('IT', 'HR') OR salary BETWEEN 3000 AND 5000 OR NOT (email IS NULL OR status = 'INACTIVE')

        // 示例 3：用于 SQL 查询
        String sql = "SELECT * FROM employees WHERE " + condition1;
        System.out.println("完整 SQL: " + sql);
    }
}
