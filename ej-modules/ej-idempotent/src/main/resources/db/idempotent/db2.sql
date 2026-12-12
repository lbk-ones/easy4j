create table sys_key_idempotent
(
    ide_key     varchar(512) not null primary key,
    expire_date timestamp not null
);
comment on table sys_key_idempotent is '幂等业务键';
comment on column sys_key_idempotent.ide_key is '业务键';
comment on column sys_key_idempotent.expire_date is '过期时间';
