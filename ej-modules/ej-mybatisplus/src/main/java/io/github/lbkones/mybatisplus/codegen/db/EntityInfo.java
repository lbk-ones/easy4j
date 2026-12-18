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
package io.github.lbkones.mybatisplus.codegen.db;

import io.github.lbkones.pure.math.RandomUtil;
import io.github.lbkones.mybatisplus.codegen.GlobalGenConfig;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
@EqualsAndHashCode(callSuper = true)
@Data
@Accessors(chain = true)
public class EntityInfo extends GlobalGenConfig implements Serializable {

    private String tableName = "";

    /**
     * 去除掉表前缀
     */
    String schema = "";

    String description = "";



    List<EFieldInfo> fieldInfoList = new ArrayList<>();
    List<EFieldInfo> auditFields = new ArrayList<>();

    /**
     * 是否继承 AutoAudit
     */
    boolean hasExtend = false;

    Set<String> importList = new HashSet<>();

    String serialVersionId = String.valueOf(RandomUtil.randomLong());

    private boolean sameTableField;

    private boolean sameSchema;


    // 在 io.github.lbkones.mybatisplus.codegen.entity.EntityGen 生成的时候 适配 GenDto
    // 实体名称 驼峰 帕斯卡命名发 必须是大写
    String domainName;

    // 中文描述
    String cnDesc;

    // 返回的dto名称
    String returnDtoName;


    // 数据库实体类名称
    String entityName;

    @Data
    @Accessors(chain = true)
    public static class EFieldInfo {
        private boolean hasPrimaryKey;
        private String dbName = "";
        private String name = "";
        private String description = "";
        private String type = "";
        private boolean hasAutoincrement;
        private boolean hasTableField;
        private String mybatisJdbcType;
        private boolean sameTableField;
        private boolean sameSchema;
    }
}
