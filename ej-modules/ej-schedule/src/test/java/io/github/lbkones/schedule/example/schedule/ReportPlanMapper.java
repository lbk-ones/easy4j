package io.github.lbkones.schedule.example.schedule;

import io.github.lbkones.dbaccess.Page;
import io.github.lbkones.dbaccess.orm.IDBAccessBase;
import io.github.lbkones.dbaccess.orm.conditions.UpdateBuild;
import io.github.lbkones.dbaccess.orm.conditions.WhereBuild;

import java.util.List;

/**
 * 通过 ORM 读取计划并在业务事务中领取一次性行。条件使用实体属性，由方言处理列名和分页。
 */
public interface ReportPlanMapper extends IDBAccessBase<ReportPlan> {
    String ID = "planId";
    String COMPLETED = "completedExecution";

    /**
     * 按主键向后翻页，前面行的完成状态随 Worker 提交而变化，不影响下一页的起点。
     *
     * @param lastId 已读的最大主键，首页传空
     * @param size 每次最多读取的行数，必须大于零
     * @return 按主键升序的未完成行及周期行，没有更多数据时为空列表
     */
    default List<ReportPlan> nextBatch(Long lastId, int size) {
        var where = WhereBuild.get()
                .isNull(COMPLETED)
                .gt(lastId != null, ID, lastId)
                .asc(ID);
        var page = queryPage(where, new Page<>(1, size));
        return page.getTotal() == 0 ? List.of() : page.getRecords(ReportPlan.class);
    }

    /**
     * 仅允许尚未完成的 ONCE 行进入本次业务处理。此处的更新与报表写入必须同事务提交。
     *
     * @param id 计划主键
     * @param executionId 当前 Worker 收到的流水号
     * @return 行仍存在且本次抢到处理权时为真
     */
    default boolean claimOnce(long id, String executionId) {
        return update(UpdateBuild.get()
                .set(true, COMPLETED, executionId)
                .eq(ID, id)
                .eq("runMode", ReportPlan.ONCE)
                .isNull(COMPLETED)) == 1;
    }
}
