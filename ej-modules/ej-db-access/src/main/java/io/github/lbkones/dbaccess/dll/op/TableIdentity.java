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
package io.github.lbkones.dbaccess.dll.op;

/**
 * JDBC 用于区分数据库对象的标识，不携带 SQL 标识符外层引号。
 *
 * @param catalog 数据库目录，MySQL 中通常对应数据库名
 * @param schema 表所在模式，数据库不使用此维度时可以为空
 * @param name 表或视图名，构造范围标识时允许为空
 */
public record TableIdentity(String catalog, String schema, String name) {
}
