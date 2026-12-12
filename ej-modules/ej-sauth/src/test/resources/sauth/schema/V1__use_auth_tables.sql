/*
 * 由 Flyway 的首个版本直接访问所有认证表和新菜单列。
 * 缺少任何一张表都必须在本次迁移中报错，不能依赖之后的单例回调。
 */
insert into sys_sec_tenant (tenant_id, display_name) values (9901, '迁移租户');
select user_id from sys_sec_user;
select session_id from sys_sec_session;
select * from sys_sec_member;
select * from sys_sec_role;
select parent_code from sys_sec_permission;
select * from sys_sec_user_role;
select * from sys_sec_role_perm;
select * from sys_sec_audit;
select * from sys_sec_org;
select * from sys_sec_dept;
select * from sys_sec_app;
select * from sys_sec_app_link;
select * from sys_sec_dict;
select * from sys_sec_dict_item;
select * from sys_sec_setting;
