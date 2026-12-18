/*
 * Licensed to Apache Software Foundation (ASF) under one or more contributor
 * license agreements. See the NOTICE file distributed with
 * this work for additional information regarding copyright
 * ownership. Apache Software Foundation (ASF) licenses this file to you under
 * the Apache License, Version 2.0 (the "License"); you may
 * not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */

package io.github.lbkones.registry;

/**
 * 描述注册路径下单条记录的变化。监听者通过订阅前缀区分观察范围，
 * 通过完整路径定位变化的记录。对象允许在发布前链式赋值，回调时应按只读使用。
 */
public class Event {

    /**
     * 本次事件对应的订阅前缀。
     */
    private String key;
    /**
     * 变化记录的完整路径。
     */
    private String path;
    /**
     * 注册内容，删除事件携带前一次读取到的内容。
     */
    private String data;
    /**
     * 与上一次记录相比的变化类型。
     */
    private Type type;

    /**
     * 使用已知的订阅范围与变化内容构建事件，参数由注册后端提供。
     *
     * @param key 订阅路径前缀
     * @param path 发生变化的记录完整路径
     * @param data 对应的注册值，删除时为旧值
     * @param type 本次变化类型
     */
    public Event(String key, String path, String data, Type type) {
        this.key = key;
        this.path = path;
        this.data = data;
        this.type = type;
    }

    /**
     * 创建尚未填充的事件，允许注册后端在发布前逐项填入数据。
     */
    public Event() {
    }

    /**
     * 开始构造一条独立的注册变更事件。
     *
     * @return 仅供本次构造使用的可变构建器
     */
    public static EventBuilder builder() {
        return new EventBuilder();
    }

    /**
     * 读取订阅时观察的路径前缀。
     *
     * @return 订阅时观察的路径前缀，尚未设置时为空
     */
    public String key() {
        return this.key;
    }

    /**
     * 读取发生变化的记录完整路径。
     *
     * @return 发生变化的记录完整路径，尚未设置时为空
     */
    public String path() {
        return this.path;
    }

    /**
     * 读取记录的值，删除事件使用删除前的值。
     *
     * @return 记录的值，删除事件使用删除前的值，尚未设置时为空
     */
    public String data() {
        return this.data;
    }

    /**
     * 读取记录发生的变化类型。
     *
     * @return 记录发生的变化类型，尚未设置时为空
     */
    public Type type() {
        return this.type;
    }

    /**
     * 在发布之前更新事件中的订阅时观察的路径前缀。
     *
     * @param key 订阅时观察的路径前缀
     * @return 当前事件，允许继续设置其他字段
     */
    public Event key(String key) {
        this.key = key;
        return this;
    }

    /**
     * 在发布之前更新事件中的发生变化的记录完整路径。
     *
     * @param path 发生变化的记录完整路径
     * @return 当前事件，允许继续设置其他字段
     */
    public Event path(String path) {
        this.path = path;
        return this;
    }

    /**
     * 在发布之前更新事件中的记录的值。
     *
     * @param data 记录的值，删除事件使用删除前的值
     * @return 当前事件，允许继续设置其他字段
     */
    public Event data(String data) {
        this.data = data;
        return this;
    }

    /**
     * 在发布之前更新事件中的记录发生的变化类型。
     *
     * @param type 记录发生的变化类型
     * @return 当前事件，允许继续设置其他字段
     */
    public Event type(Type type) {
        this.type = type;
        return this;
    }

    /**
     * 沿用原有的事件文本格式，输出中含注册值，调用方应注意敏感数据。
     *
     * @return 包含路径、注册值和变化类型的文本
     */
    @Override
    public String toString() {
        return "Event(key=" + this.key() + ", path=" + this.path() + ", data=" + this.data() + ", type=" + this.type()
                + ")";
    }

    /**
     * 根据前后两次观察结果确定的记录变化类型。
     */
    public enum Type {
        /**
         * 新发现的注册记录。
         */
        ADD,
        /**
         * 原有注册记录已消失。
         */
        REMOVE,
        /**
         * 相同记录路径上的值发生变化。
         */
        UPDATE
    }

    /**
     * 缓存构建一条事件所需的字段。实例限当前线程使用，每次构建都返回独立的事件。
     */
    public static class EventBuilder {

        private String key;
        private String path;
        private String data;
        private Type type;

        /**
         * 由事件类的静态工厂创建，各字段初始为空。
         */
        EventBuilder() {
        }

        /**
         * 为待构建的事件指定订阅时观察的路径前缀。
         *
         * @param key 订阅时观察的路径前缀
         * @return 当前构建器，供后续链式调用
         */
        public EventBuilder key(String key) {
            this.key = key;
            return this;
        }

        /**
         * 为待构建的事件指定发生变化的记录完整路径。
         *
         * @param path 发生变化的记录完整路径
         * @return 当前构建器，供后续链式调用
         */
        public EventBuilder path(String path) {
            this.path = path;
            return this;
        }

        /**
         * 为待构建的事件指定记录的值。
         *
         * @param data 记录的值，删除事件使用删除前的值
         * @return 当前构建器，供后续链式调用
         */
        public EventBuilder data(String data) {
            this.data = data;
            return this;
        }

        /**
         * 为待构建的事件指定记录发生的变化类型。
         *
         * @param type 记录发生的变化类型
         * @return 当前构建器，供后续链式调用
         */
        public EventBuilder type(Type type) {
            this.type = type;
            return this;
        }

        /**
         * 将当前字段复制到新的事件，不清空构建器。
         *
         * @return 包含当前字段的事件，未赋值的字段保留空值
         */
        public Event build() {
            return new Event(key, path, data, type);
        }

        /**
         * 沿用构建器原有的文本格式，输出中含尚未发布的注册值。
         *
         * @return 当前已设置字段的文本描述
         */
        @Override
        public String toString() {
            return "Event.EventBuilder(key=" + this.key + ", path=" + this.path + ", data=" + this.data + ", type="
                    + this.type + ")";
        }
    }
}
