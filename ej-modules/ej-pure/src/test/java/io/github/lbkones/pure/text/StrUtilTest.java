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
package io.github.lbkones.pure.text;

import org.junit.Test;

import static org.junit.Assert.*;

/**
 * 验证多值匹配和历史文本空白处理，确保原有基础方法的空值约定保持不变。
 */
public class StrUtilTest {

    /**
     * 机构类型按内容严格匹配，候选项允许空引用和可变字符序列。
     */
    @Test
    public void comparesCandidatesByContentAndCase() {
        assertTrue(StrUtil.equalsAny("1", "0", new StringBuilder("1"), "2"));
        assertTrue(StrUtil.equalsAny(null, "0", null));
        assertFalse(StrUtil.equalsAny("org", "ORG", null));
        assertFalse(StrUtil.equalsAny("org"));
        assertFalse(StrUtil.equalsAny(null, (CharSequence[]) null));
    }

    /**
     * 多个备选字段均缺失或只含不可见字符时视为空白，存在有效值时保留其原文。
     */
    @Test
    public void checksAllInputsAndDefaultsWithoutTrimmingValues() {
        assertTrue(StrUtil.isAllBlank());
        assertTrue(StrUtil.isAllBlank((CharSequence[]) null));
        assertTrue(StrUtil.isAllBlank(null, "", " \t\n", "\u00a0\u3000\ufeff\u200c"));
        assertFalse(StrUtil.isAllBlank(" ", "0", null));
        assertTrue(StrUtil.isBlankText(null));
        assertFalse(StrUtil.hasNonBlankText(null));
        assertEquals("默认", StrUtil.blankTextToDefault("\u00a0", "默认"));
        assertEquals(" 值 ", StrUtil.blankTextToDefault(new StringBuilder(" 值 "), "默认"));
        assertFalse(StrUtil.isBlank("\u00a0"));
    }

    /**
     * 字典代码可能是文本或数值，保留零值；成组必填项缺失或仅有不可见字符时校验失败。
     */
    @Test
    public void checksGenericCodesAndRequiredTextFields() {
        assertTrue(StrUtil.isBlankText((Object) null));
        assertTrue(StrUtil.isBlankText((Object) new StringBuilder("\u00a0")));
        assertFalse(StrUtil.isBlankText(0));
        assertFalse(StrUtil.isBlankText(false));
        assertTrue(StrUtil.hasBlankText());
        assertTrue(StrUtil.hasBlankText((CharSequence[]) null));
        assertTrue(StrUtil.hasBlankText("值", null));
        assertTrue(StrUtil.hasBlankText("\ufeff", "类型"));
        assertFalse(StrUtil.hasBlankText("0", "类型"));
        assertFalse(StrUtil.hasBlank("\ufeff", "类型"));
    }

    /**
     * 裁剪仅清理两端，区分空值和空串；旧 trim 方法在收到空引用时仍返回空串。
     */
    @Test
    public void trimsOnlyBoundaryBlanksAndPreservesNull() {
        String blanks = "\u00a0\u3000\ufeff\u202a\0\u3164\u2800\u200c\u180e";
        assertEquals("", StrUtil.trim(null));
        assertNull(StrUtil.trimBlank(null));
        assertNull(StrUtil.trimBlankToNull(null));
        assertNull(StrUtil.trimBlankToNull(blanks));
        assertEquals("", StrUtil.trimBlank(blanks));
        assertEquals("A\u00a0B", StrUtil.trimBlankToNull(blanks + "A\u00a0B" + blanks));
        assertEquals("机构", StrUtil.trimBlank(new StringBuilder(" 机构 ")));
    }
}
