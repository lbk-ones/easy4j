create table sys_leaf_alloc
(
    biz_tag     varchar(128) not null primary key,
    max_id      bigint not null default 1,
    step        integer not null,
    description varchar(256),
    update_time timestamp default current timestamp
);
comment on table sys_leaf_alloc is '分布式主键号段';
comment on column sys_leaf_alloc.biz_tag is '业务键';
comment on column sys_leaf_alloc.max_id is '当前已分配的最大 ID';
comment on column sys_leaf_alloc.step is '初始步长和动态调整的最小步长';
comment on column sys_leaf_alloc.description is '业务键描述';
comment on column sys_leaf_alloc.update_time is '更新时间';
