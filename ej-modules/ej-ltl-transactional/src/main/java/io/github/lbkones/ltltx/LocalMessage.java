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
package io.github.lbkones.ltltx;

import io.github.lbkones.dbaccess.annotations.JdbcColumn;
import io.github.lbkones.dbaccess.annotations.JdbcTable;
import lombok.Data;

import java.io.Serializable;

/**
 * 业务事务中持久化的本地消息，也用于投递和管理查询。
 * 处理器可以按消息 ID 做幂等，投递状态由模块通过数据库中的租约令牌维护。
 */
@Data
@JdbcTable(name = "sys_local_message")
public class LocalMessage implements Serializable {

    /**
     * 等待首发或下次重试。
     */
    public static final Integer PENDING = 0;
    /**
     * 已处理成功。
     */
    public static final Integer SENT = 1;

    /**
     * 已被某一投递尝试领取。
     */
    public static final Integer PROCESSING = 2;

    /**
     * 已用完尝试次数，等待人工处理或重新入队。
     */
    public static final Integer DEAD = 3;

    @JdbcColumn(name = "msg_id", isPrimaryKey = true)
    private String msgId;
    private String businessKey;
    private String content;
    private Integer maxRetries;
    private Integer status;
    /**
     * 消息写入时间，使用 Unix 毫秒。
     */
    private Long createdAt;
    /**
     * 最近一次状态转换时间，使用 Unix 毫秒。
     */
    private Long updatedAt;

    private String errorMessage;

    private String topic;
    private Integer deliveryAttempts;
    /**
     * 下一次允许领取的时间，使用 Unix 毫秒。
     */
    private Long nextAttemptAt;
    /**
     * 当前领取到期的时间，使用 Unix 毫秒。
     */
    private Long leaseUntil;
    private String claimToken;
}
