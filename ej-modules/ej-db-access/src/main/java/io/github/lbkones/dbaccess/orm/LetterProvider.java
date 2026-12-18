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
package io.github.lbkones.dbaccess.orm;


import io.github.lbkones.pure.collection.ListTs;
import io.github.lbkones.pure.collection.SetUtil;

import java.util.Locale;
import java.util.List;
import java.util.Set;

/**
 * 为单次联表查询分配未被显式使用的表别名，预置名称按原顺序复用。
 * 每个查询独占一个游标，不能跨线程共享。
 */
public class LetterProvider {

    private static final List<String> ALIASES;

    static {
        List<String> names = ListTs.newArrayList();
        for (char letter = 'a'; letter <= 'z'; letter++) names.add(String.valueOf(letter));
        for (char letter = 'a'; letter <= 'z'; letter++) names.add(letter + "1");
        ALIASES = List.copyOf(names);
    }

    private final List<String> letters;
    private int currentIndex;

    /**
     * 排除显式别名。字符转换成字符串后再比较，避免把已存在的 a 再分配给其他表。
     *
     * @param excluded 要排除的别名，空时直接使用预置序列
     */
    public LetterProvider(Set<String> excluded) {
        if (ListTs.isEmpty(excluded)) {
            letters = ALIASES;
        } else {
            var names = ListTs.map(excluded, name -> name.toLowerCase(Locale.ROOT));
            letters = ListTs.filter(ALIASES, name -> !names.contains(name));
        }
    }

    /**
     * 获取下一个字母
     * @return 下一个字母，如果已遍历完所有字母则返回null
     */
    public String next() {
        if (currentIndex >= letters.size()) {
            return null;
        }
        return letters.get(currentIndex++);
    }

    /**
     * 重置索引，从第一个字母开始
     */
    public void reset() {
        currentIndex = 0;
    }

    /**
     * 判断是否还有下一个字母
     */
    public boolean hasNext() {
        return currentIndex < letters.size();
    }

    /**
     * 获取剩余字母个数
     */
    public int remainingCount() {
        return letters.size() - currentIndex;
    }

    /**
     * 测试示例
     */
    public static void main(String[] args) {
        // 示例1：不排除任何字母
        System.out.println("示例1：不排除任何字母");
        LetterProvider provider1 = new LetterProvider(null);
        for (int i = 0; i < 5; i++) {
            System.out.println(provider1.next());
        }

        // 示例2：排除某些字母
        System.out.println("\n示例2：排除 a, B, z");
        Set<String> excluded = SetUtil.newHashSet();
        excluded.add("a");
        excluded.add("B");
        excluded.add("z");
        LetterProvider provider2 = new LetterProvider(excluded);
        
        while (provider2.hasNext()) {
            System.out.print(provider2.next() + " ");
        }
        System.out.println();

        // 示例3：重置测试
        System.out.println("\n示例3：重置后重新遍历");
        provider2.reset();
        for (int i = 0; i < 5; i++) {
            System.out.println(provider2.next());
        }
    }
}
