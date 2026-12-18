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
package io.github.lbkones.mybatisplus.codegen.servlet;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;


@Data
public class PreviewRes {

    public List<PInfo> infoList = new ArrayList<>();

    @Data
    @NoArgsConstructor
    public static class PInfo {
        public String tagName;
        List<PItem> itemList = new ArrayList<>();

        public PInfo(String tagName) {
            this.tagName = tagName;
        }

        public void add(String fileName, String preview) {
            PItem pItem = new PItem();
            pItem.setFileName(fileName);
            pItem.setPreview(preview);
            itemList.add(pItem);
        }
    }

    @Data
    public static class PItem {
        public String fileName;
        // 显示结果
        public String preview;
    }

    public void add(PInfo pInfo) {
        if (null != pInfo && !pInfo.getItemList().isEmpty()) infoList.add(pInfo);
    }

}
