create table sys_work_ip
(
    ip  varchar(100) not null primary key,
    num integer
);
comment on table sys_work_ip is '分布式主键节点 IP 记录';
comment on column sys_work_ip.ip is '节点 IP 地址';
comment on column sys_work_ip.num is '雪花算法工作节点编号';
