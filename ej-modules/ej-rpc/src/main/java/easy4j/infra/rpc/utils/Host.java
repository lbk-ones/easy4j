/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements. See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"), you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package easy4j.infra.rpc.utils;

import easy4j.infra.rpc.protocol.RpcProtocols;
import lombok.Getter;
import lombok.NonNull;

import java.io.Serializable;
import java.net.URI;
import java.util.Objects;

@Getter
public class Host implements Serializable {
    public static final Host EMPTY = new Host();

    private String ip;
    private int port;
    private String protocol;

    public Host() {
    }

    public Host(String ip, int port) {
        this.ip = ip.startsWith("[") && ip.endsWith("]") ? ip.substring(1, ip.length() - 1) : ip;
        this.port = port;
    }

    public Host(String address) {
        int scheme = address.indexOf("://");
        String authority = scheme < 0 ? address : address.substring(scheme + 3);
        // The registry historically wrote IPv6 addresses without brackets.
        int colon = authority.lastIndexOf(':');
        if (colon <= 0) {
            throw new IllegalArgumentException("Invalid RPC address: " + address);
        }
        if (scheme < 0 && authority.indexOf(':') < colon && !authority.startsWith("[")) {
            authority = "[" + authority.substring(0, colon) + "]" + authority.substring(colon);
        }
        URI uri = URI.create((scheme < 0 ? "easy4j" : address.substring(0, scheme)) + "://" + authority);
        int parsedPort = uri.getPort();
        if (uri.getHost() == null || parsedPort < 1 || parsedPort > 65535 || uri.getUserInfo() != null
                || uri.getQuery() != null || uri.getFragment() != null || !uri.getPath().isEmpty()) {
            throw new IllegalArgumentException("Invalid RPC address: " + address);
        }
        String hostname = uri.getHost();
        ip = hostname.startsWith("[") ? hostname.substring(1, hostname.length() - 1) : hostname;
        port = parsedPort;
        protocol = scheme < 0 ? null : RpcProtocols.normalize(uri.getScheme());
    }

    public String getAddress() {
        return (ip != null && ip.indexOf(':') >= 0 ? "[" + ip + "]" : ip) + ":" + port;
    }

    public static Host of(@NonNull String address) {
        return new Host(address);
    }

    @Override
    public boolean equals(Object value) {
        if (this == value) {
            return true;
        }
        if (value == null || getClass() != value.getClass()) {
            return false;
        }
        Host host = (Host) value;
        return port == host.port && Objects.equals(ip, host.ip);
    }

    @Override
    public int hashCode() {
        return Objects.hash(ip, port);
    }

    @Override
    public String toString() {
        return protocol == null ? getAddress() : protocol + "://" + getAddress();
    }
}
