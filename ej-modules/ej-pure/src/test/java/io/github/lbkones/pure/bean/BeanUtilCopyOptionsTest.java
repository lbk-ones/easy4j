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
package io.github.lbkones.pure.bean;

import io.github.lbkones.pure.bean.BeanUtil.CopyOptions;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * 通过公开的属性拷贝入口验证局部更新策略和默认策略对已有值的处理。
 */
public class BeanUtilCopyOptionsTest {

    /**
     * 局部更新应覆盖名称、保留未提供的分值，并允许用空字符串清空备注。
     */
    @Test
    public void ignoresNullValuesButOverwritesProvidedProperties() {
        Item patch = new Item();
        patch.name = "新名称";
        patch.note = "";
        Item target = new Item();
        target.name = "原名称";
        target.note = "原备注";
        target.score = 7;

        BeanUtil.copyProperties(patch, target, CopyOptions.IGNORE_NULL_VALUES);

        assertEquals("新名称", target.name);
        assertEquals("", target.note);
        assertEquals(Integer.valueOf(7), target.score);
    }

    /**
     * 空文本转换为整数后得到空引用，局部更新应跳过该值，后续默认拷贝仍应清空目标属性。
     */
    @Test
    public void skipsConvertedNullWithoutChangingDefaultCopy() {
        Item target = new Item();
        target.score = 7;
        Map<String, String> patch = Map.of("score", "");

        BeanUtil.copyProperties(patch, target, CopyOptions.IGNORE_NULL_VALUES);
        assertEquals(Integer.valueOf(7), target.score);

        BeanUtil.copyProperties(patch, target);
        assertNull(target.score);
    }

    /**
     * 用可写字段模拟同名属性更新，每个用例单独创建源对象和目标对象。
     */
    public static class Item {
        public String name;
        public String note;
        public Integer score;
    }
}
