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
package io.github.lbkones.common.utils;

import io.github.lbkones.common.utils.json.JacksonUtil;
import io.github.lbkones.pure.bean.BeanUtil;
import io.github.lbkones.pure.jdbc.JdbcUrlUtil;
import io.github.lbkones.pure.core.LogUtil;
import io.github.lbkones.pure.text.StrUtil;
import io.github.lbkones.pure.crypto.JwtUtil;
import io.github.lbkones.pure.crypto.SecureUtil;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证工具依赖移除后，SQL 元数据映射、字段拆分和签名令牌保持预期行为。
 */
class ToolRemovalMigrationTest {

    /**
     * 验证大小写和下划线不同的 JDBC 元数据键能写入目标属性。
     */
    @Test
    void mapsUppercaseJdbcColumns() {
        BeanUtil.CopyOptions options = new BeanUtil.CopyOptions(true, true, Set.of(), true, false);
        Metadata metadata = BeanUtil.mapToBean(Map.of("DATA_TYPE", "varchar"), Metadata.class, options);
        assertThat(metadata.getDataType()).isEqualTo("varchar");
        assertThat(JdbcUrlUtil.identifyDriver("jdbc:h2:mem:test")).isEqualTo("org.h2.Driver");
    }

    /**
     * 验证字面分隔符及连续、末尾的空字段均按协议保留。
     */
    @Test
    void keepsEmptyLiteralFields() {
        assertThat(StrUtil.splitFields("a..", ".")).containsExactly("a", "", "");
        assertThat(StrUtil.splitFields("a, ,", ',')).containsExactly("a", " ", "");
    }

    /**
     * 验证 JWT 使用固定的算法，并在获取声明前验证签名。
     */
    @Test
    void verifiesJwtBeforeExposingClaims() {
        byte[] key = "test-key-for-hs256-test-only".getBytes(StandardCharsets.UTF_8);
        byte[] payload = "{\"un\":\"sample\"}".getBytes(StandardCharsets.UTF_8);
        Function<String, String> algorithm = header -> JacksonUtil.parseObject(header).path("alg").asString();
        String signed = JwtUtil.signHs256(payload, key);
        assertThat(JwtUtil.verifyHs256(signed, key, algorithm)).containsExactly(payload);
        assertThat(JwtUtil.verifyHs256(signed, "another-key".getBytes(StandardCharsets.UTF_8), algorithm)).isNull();

        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        String incorrectHeader = encoder.encodeToString("{\"alg\":\"none\"}".getBytes(StandardCharsets.UTF_8));
        String body = incorrectHeader + "." + encoder.encodeToString(payload);
        String wrongAlgorithm = body + "." + encoder.encodeToString(SecureUtil.hmacSha256(key).digest(body));
        assertThat(JwtUtil.verifyHs256(wrongAlgorithm, key, algorithm)).isNull();
    }

    /**
     * 使用迁移前生成的固定令牌，验证线上旧会话的签名和毫秒级过期时间可以按原格式读取。
     */
    @Test
    void acceptsPreviouslyIssuedToken() {
        String token = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9."
                + "eyJ1biI6ImZpeHR1cmUiLCJleHAiOjE3MDAwMDAwMDAwMDB9."
                + "ta0ivtWYx9eNme5C5fzlOWnkbdmJBMYQ6h4M_QYHKAA";
        byte[] key = "easy4j-test-key".getBytes(StandardCharsets.UTF_8);
        byte[] payload = JwtUtil.verifyHs256(token, key, header -> JacksonUtil.parseObject(header).path("alg").asString());
        assertThat(payload).isNotNull();
        var claims = JacksonUtil.parseObject(new String(payload, StandardCharsets.UTF_8));
        assertThat(claims.path("un").asString()).isEqualTo("fixture");
        assertThat(claims.path("exp").asLong()).isEqualTo(1_700_000_000_000L);
    }

    /**
     * 验证常用日志占位符、安全降级和历史前缀的输出格式。
     */
    @Test
    void formatsLogMessagesWithLegacyPrefix() {
        assertThat(LogUtil.compact("{}: %s", "a", "b")).isEqualTo("[[EASY4J]] -> a: b");
        assertThat(LogUtil.compact("{} load 90%", "a")).isEqualTo("[[EASY4J]] -> {} load 90%");
        assertThat(LogUtil.compact("  ")).isEmpty();
    }

    /**
     * 只包含一个元数据字段的测试 Bean。
     */
    public static final class Metadata {
        private String dataType;

        /**
         * 获取列类型。
         *
         * @return 类型文本
         */
        public String getDataType() {
            return dataType;
        }

        /**
         * 设置列类型。
         *
         * @param dataType 类型文本
         */
        public void setDataType(String dataType) {
            this.dataType = dataType;
        }
    }
}
