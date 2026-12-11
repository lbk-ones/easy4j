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
package easy4j.module.sauth.domain;

import easy4j.infra.dbaccess.TempDataSource;
import easy4j.infra.dbaccess.dll.op.DynamicDDL;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;

class SecuritySessionTest {


    DataSource getDataSource() {
        return new TempDataSource("org.postgresql.Driver", "jdbc:postgresql://10.0.32.19:30163/ds", "drhi_user", "drhi_password");
    }

    @Test
    void getUserId() {
        String s;
        try (DynamicDDL dynamicDDL = new DynamicDDL(getDataSource(), null, SecuritySession.class)) {
            s = dynamicDDL.autoDDLByJavaClass(true);
        }
        System.out.println(s);
    }
}