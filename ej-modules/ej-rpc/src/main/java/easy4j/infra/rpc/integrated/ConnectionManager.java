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
package easy4j.infra.rpc.integrated;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

/**
 * 连接管理
 *
 * @author bokun
 * @since 2.0.1
 */
public interface ConnectionManager {

    /**
     * getDataSource
     *
     * @return DataSource
     */
    DataSource getDataSource();

    /**
     * getConnection
     *
     * @return Connection
     */
    Connection getConnection() throws SQLException;

    /**
     * releaseConnection
     */
    void releaseConnection(Connection connection);


}
