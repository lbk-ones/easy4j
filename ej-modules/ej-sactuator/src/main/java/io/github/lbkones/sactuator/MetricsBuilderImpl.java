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
package io.github.lbkones.sactuator;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Timer;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class MetricsBuilderImpl implements MetricsBuilder{


    private final static Map<String,Counter> counterMap = new ConcurrentHashMap<>();
    private final static Map<String,Timer> timerMap = new ConcurrentHashMap<>();


    @Override
    public Counter buildCounter(String name, String desc, Iterable<Tag> tags) {
        return counterMap.computeIfAbsent(name,na-> Counter.builder(na).description(desc).tags(tags).register(Metrics.globalRegistry));
    }

    @Override
    public Timer buildTimer(String name, String desc, Iterable<Tag> tags) {
        return timerMap.computeIfAbsent(name,na-> Timer.builder(na).description(desc).tags(tags).register(Metrics.globalRegistry));
    }

    @Override
    public Counter getCounter(String name) {
        return counterMap.get(name);
    }

    @Override
    public Timer getTimer(String name) {
        return timerMap.get(name);
    }
}
