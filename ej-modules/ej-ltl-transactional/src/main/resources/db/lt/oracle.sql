-- 业务事务持久化消息。时间字段统一使用 Unix 毫秒。
create table sys_local_message
(
    msg_id            varchar2(36) not null,
    topic             varchar2(255 char) not null,
    business_key      varchar2(255 char),
    content           clob not null,
    status            number(10) not null,
    max_retries       number(10) not null,
    delivery_attempts number(10) not null,
    next_attempt_at   number(19),
    lease_until       number(19),
    claim_token       varchar2(36),
    error_message     clob,
    created_at        number(19) not null,
    updated_at        number(19) not null,
    constraint pk_sys_local_message primary key (msg_id)
);

create index idx_ltl_ready on sys_local_message (status, next_attempt_at, created_at, msg_id);
create index idx_ltl_lease on sys_local_message (status, lease_until, msg_id);
create index idx_ltl_sent on sys_local_message (status, updated_at, msg_id);
