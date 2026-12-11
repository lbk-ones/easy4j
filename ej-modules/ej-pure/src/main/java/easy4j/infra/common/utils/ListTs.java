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
package easy4j.infra.common.utils;

/**
 * 为仍引用旧包名的源码提供集合工具入口。
 * 静态方法统一由 ej-pure 的新包实现，本类不持有状态或资源。
 *
 * @see io.github.lbkones.pure.collection.ListTs
 */
public class ListTs extends io.github.lbkones.pure.collection.ListTs {

    /**
     * 保留公开无参构造器，供已有实例化代码和子类调用。
     */
    public ListTs() {
    }
}
