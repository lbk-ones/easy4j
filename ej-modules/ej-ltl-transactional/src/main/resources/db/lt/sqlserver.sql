-- 业务事务持久化消息。时间字段统一使用 Unix 毫秒。
create table sys_local_message
(
    msg_id            nvarchar(36) not null,
    topic             nvarchar(255) not null,
    business_key      nvarchar(255),
    content           nvarchar(max) not null,
    status            integer not null,
    max_retries       integer not null,
    delivery_attempts integer not null,
    next_attempt_at   bigint,
    lease_until       bigint,
    claim_token       nvarchar(36),
    error_message     nvarchar(max),
    created_at        bigint not null,
    updated_at        bigint not null,
    constraint pk_sys_local_message primary key (msg_id)
);

create index idx_ltl_ready on sys_local_message (status, next_attempt_at, created_at, msg_id);
create index idx_ltl_lease on sys_local_message (status, lease_until, msg_id);
create index idx_ltl_sent on sys_local_message (status, updated_at, msg_id);
