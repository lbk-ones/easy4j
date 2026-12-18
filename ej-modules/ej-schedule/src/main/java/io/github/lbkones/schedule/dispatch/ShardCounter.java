package io.github.lbkones.schedule.dispatch;

import io.github.lbkones.sactuator.MetricsFactory;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 进程内所有中心共享的分片计数名称，复用框架已有的线程安全计数器缓存。
 * 不把任务键、批次号、分片编号和节点写入标签，避免超大批次持续创建新指标。
 */
@Slf4j
enum ShardCounter {
    SUCCESS("success", "成功分片数"),
    ERROR("error", "失败、拒绝和超时分片数"),
    RETRY("retry", "明确未受理后的分片重试数"),
    SKIPPED("skipped", "批次结束时未派发的分片数");

    private final String metric;
    private final String description;
    private final AtomicBoolean warned = new AtomicBoolean();

    /**
     * 只记录固定名称和描述，等首次使用时再向框架取得对应计数器。
     *
     * @param suffix 指标后缀，必须在本枚举中唯一
     * @param description 在监控端展示的计数含义
     */
    ShardCounter(String suffix, String description) {
        this.metric = "easy4j.schedule.shard." + suffix;
        this.description = description;
    }

    /**
     * 统计新发生的事件。采集失败不改变业务结果，连续故障期间每个指标仅告警一次，
     * 避免外部指标系统异常时为每个分片重复打印堆栈。
     *
     * @param count 本次新增数量，必须大于零
     */
    void add(int count) {
        try {
            MetricsFactory.getInstance().buildCounter(metric, description, List.of()).increment(count);
            if (warned.get()) {
                warned.set(false);
            }
        } catch (RuntimeException failure) {
            if (warned.compareAndSet(false, true)) {
                log.warn("累计分片指标失败，名称={}", metric, failure);
            }
        }
    }
}
