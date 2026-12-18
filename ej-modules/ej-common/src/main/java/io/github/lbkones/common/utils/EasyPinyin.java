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

import io.github.lbkones.pure.text.PinyinUtil;

/**
 * 使用 ej-pure 的拼音转换工具生成全拼和首字母编码，供业务方按需选用大小写格式。
 */
public class EasyPinyin {
    
    /**
     * 获取中文首字母缩写（大写）
     */
    public static String getPinyinFirstUpper(String chinese) {
        if (chinese == null || chinese.trim().isEmpty()) {
            return "";
        }
        try {
            // 获取首字母缩写并转为大写
            return PinyinUtil.getFirstLetter(chinese,"").toUpperCase();
        } catch (IllegalStateException e) {
            e.printStackTrace();
            return "";
        }
    }
    public static String getPinyinFirstLower(String chinese) {
        if (chinese == null || chinese.trim().isEmpty()) {
            return "";
        }
        try {
            // 获取首字母缩写并转为大写
            return PinyinUtil.getFirstLetter(chinese,"").toLowerCase();
        } catch (IllegalStateException e) {
            e.printStackTrace();
            return "";
        }
    }
    
    /**
     * 获取中文全拼（大写）
     */
    public static String getFullPinyinUpper(String chinese) {
        if (chinese == null || chinese.trim().isEmpty()) {
            return "";
        }
        try {
            // 获取全拼并转为大写
            return PinyinUtil.getPinyin(chinese).toUpperCase();
        } catch (IllegalStateException e) {
            e.printStackTrace();
            return "";
        }
    }
    public static String getFullPinyinLower(String chinese) {
        if (chinese == null || chinese.trim().isEmpty()) {
            return "";
        }

        try {
            // 获取全拼并转为大写
            return PinyinUtil.getPinyin(chinese).toLowerCase();
        } catch (IllegalStateException e) {
            e.printStackTrace();
            return "";
        }
    }

    public static void main(String[] args) {
        String test = "上海市浦东新区";
        System.out.println("首字母缩写: " + getPinyinFirstUpper(test)); // 输出: SHSPDXQ
        System.out.println("首字母缩写: " + getPinyinFirstLower(test)); // 输出: shspdxq
        System.out.println("全拼: " + getFullPinyinUpper(test)); // 输出: SHANG HAI SHI PU DONG XIN QU
        System.out.println("全拼: " + getFullPinyinLower(test)); // 输出: shang hai shi pu dong xin qu
    }
}
