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
package io.github.lbkones.pure.net;

import org.junit.Test;

import static org.junit.Assert.*;

/**
 * 验证独立连接解析器对 JDBC 定位符、节点列表及认证边界的处理，不启动容器或连接中间件。
 */
public class ConnectionStringTest {

    /**
     * 防止按全部分隔符拆分造成查询参数变化、密码截断或尾部分隔符丢失。
     */
    @Test
    public void preservesJdbcOptionsAndPassword() {
        String url = "jdbc:mysql://db:3306/app?sslMode=REQUIRED&encoding=UTF-8";
        ConnectionString parsed = ConnectionString.parse(url + "@writer:p@ss:word:@");
        assertEquals(url, parsed.url());
        assertEquals("writer", parsed.username());
        assertEquals("p@ss:word:@", parsed.password());
        assertFalse(parsed.toString().contains("p@ss"));
        assertFalse(parsed.toString().contains(url));
    }

    /**
     * Oracle 的服务名与 SID、Gauss 的 zenith 定位符都包含 @，驱动自身的分隔符必须留在地址里。
     */
    @Test
    public void preservesJdbcLocator() {
        for (String url : new String[]{"jdbc:oracle:thin:@//db:1521/service", "jdbc:oracle:thin:@db:1521:SID",
                "jdbc:zenith:@db:1888", "jdbc:zenith://db:1888/demo"}) {
            assertEquals(url, ConnectionString.parse(url).url());
            ConnectionString parsed = ConnectionString.parse(url + "@user:pass@word");
            assertEquals(url, parsed.url());
            assertEquals("user", parsed.username());
            assertEquals("pass@word", parsed.password());
        }
    }

    /**
     * 验证只填密码、空密码与未提供凭据三种状态不会相互替代。
     */
    @Test
    public void distinguishesEmptyAndMissingCredentials() {
        assertNull(ConnectionString.parse(null).url());
        assertNull(ConnectionString.parse("  ").password());
        assertNull(ConnectionString.parse("redis:6379@secret").username());
        assertEquals("secret", ConnectionString.parse("redis:6379@secret").password());
        assertEquals("a:b@c", ConnectionString.parse("redis:6379@:a:b@c").password());
        ConnectionString empty = ConnectionString.parse("jdbc:h2:mem:demo@sa:").withDefaults("other", "old");
        assertEquals("sa", empty.username());
        assertEquals("", empty.password());
        ConnectionString legacy = ConnectionString.parse("server").withDefaults("old", "secret");
        assertEquals("old", legacy.username());
        assertEquals("secret", legacy.password());
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> ConnectionString.parse("@user:secret"));
        assertFalse(failure.getMessage().contains("secret"));
    }

    /**
     * 提取首节点时需保留原有节点顺序并区分方括号内的 IPv6 地址和端口。
     */
    @Test
    public void readsEndpointWithoutResolvingHosts() {
        String nodes = "[2001:db8::1]:6380,cache:6379";
        ConnectionString parsed = ConnectionString.parse(nodes + "@secret");
        assertEquals(nodes, parsed.url());
        assertEquals("2001:db8::1", parsed.host());
        assertEquals(6380, parsed.port(6379));
        assertEquals(6379, ConnectionString.parse("2001:db8::1").port(6379));
        assertEquals(6379, ConnectionString.parse("redis:99999").port(6379));
        assertEquals(6379, ConnectionString.parse("redis").port(6379));
        ConnectionString http = ConnectionString.parse("https://admin:9443/status?probe=1@user:pwd");
        assertEquals("admin", http.host());
        assertEquals(9443, http.port(80));
    }
}
