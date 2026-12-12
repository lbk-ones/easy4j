-- 业务事务持久化消息。时间字段统一使用 Unix 毫秒。
create table sys_local_message
(
    msg_id            varchar(36) not null,
    topic             varchar(1020) not null,
    business_key      varchar(1020),
    content           clob(1048576) not null,
    status            integer not null,
    max_retries       integer not null,
    delivery_attempts integer not null,
    next_attempt_at   bigint,
    lease_until       bigint,
    claim_token       varchar(36),
    error_message     clob(1048576),
    created_at        bigint not null,
    updated_at        bigint not null,
    constraint pk_sys_local_message primary key (msg_id)
);

create index idx_ltl_ready on sys_local_message (status, next_attempt_at, created_at, msg_id);
create index idx_ltl_lease on sys_local_message (status, lease_until, msg_id);
create index idx_ltl_sent on sys_local_message (status, updated_at, msg_id);
