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
package io.github.lbkones.flyway;

/**
 * flyway相关常量抽离出来
 */
public class FlywayConstant {

    public static final String FLYWAY_LOCATION = "spring.flyway.locations";
    public static final String FLYWAY_CLASS_PATH_PREFIX = "classpath:db/migration/";
    public static final String FLYWAY_TABLE = "spring.flyway.table";
    public static final String FLYWAY_OUT_OF_ORDER = "spring.flyway.out-of-order";
    public static final String FLYWAY_CLEAN_DISABLED = "spring.flyway.clean-disabled";
    public static final String FLYWAY_BASELINE_ON_MIGRATE = "spring.flyway.baseline-on-migrate";
    public static final String FLYWAY_BASELINE_VERSION = "spring.flyway.baseline-version";
    public static final String FLYWAY_VALIDATE_ON_MIGRATE = "spring.flyway.validate-on-migrate";
    public static final String FLYWAY_ENABLED = "spring.flyway.enabled";
    public static final String FLYWAY_URL = "spring.flyway.url";
    public static final String FLYWAY_DRIVER_CLASS_NAME = "spring.flyway.driver-class-name";
    public static final String FLYWAY_USER = "spring.flyway.user";
    public static final String FLYWAY_PASSWORD = "spring.flyway.password";

}
