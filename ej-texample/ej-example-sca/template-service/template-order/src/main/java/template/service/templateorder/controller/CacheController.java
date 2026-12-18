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
package template.service.templateorder.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import template.service.templateapi.client.TemplateCacheApi;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@RequestMapping("cache")
@RestController
public class CacheController {

    @Autowired
    TemplateCacheApi templateCacheApi;


    public static final Map<String, String> CACHE = new ConcurrentHashMap<>();


    @PutMapping("putCache")
    public void putCache(@RequestBody Map<String, String> cache) {
        CACHE.putAll(cache);
    }

    @GetMapping("getCache")
    public Map<String, String> getCache() {
        return CACHE;
    }

    @PutMapping("syncAll")
    public String syncAll(@RequestBody Map<String, String> cache) {
        templateCacheApi.putCache(cache);
        return "ok";
    }


}
