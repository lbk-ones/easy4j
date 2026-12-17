-- 用 Spring Boot 3.5.16 管理的 Flyway 11.7.2 在 H2 2.3.232 执行 DatabaseMigrationTest 的 V1 后导出。
-- 只保留历史表和业务表，省略数据库用户与实例设置。
CREATE CACHED TABLE "PUBLIC"."sys_flyway_schema_history"(
    "installed_rank" INTEGER NOT NULL,
    "version" CHARACTER VARYING(50),
    "description" CHARACTER VARYING(200) NOT NULL,
    "type" CHARACTER VARYING(20) NOT NULL,
    "script" CHARACTER VARYING(1000) NOT NULL,
    "checksum" INTEGER,
    "installed_by" CHARACTER VARYING(100) NOT NULL,
    "installed_on" TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL,
    "execution_time" INTEGER NOT NULL,
    "success" BOOLEAN NOT NULL
);
ALTER TABLE "PUBLIC"."sys_flyway_schema_history" ADD CONSTRAINT "PUBLIC"."sys_flyway_schema_history_pk" PRIMARY KEY("installed_rank");
INSERT INTO "PUBLIC"."sys_flyway_schema_history" VALUES
(-1, NULL, '<< Flyway Schema History table created >>', 'TABLE', '', NULL, 'SA', TIMESTAMP '2026-12-17 16:02:43.617038', 0, TRUE),
(1, '1', 'init', 'SQL', 'V1__init.sql', -1003837588, 'SA', TIMESTAMP '2026-12-17 16:02:43.653833', 4, TRUE);
CREATE INDEX "PUBLIC"."sys_flyway_schema_history_s_idx" ON "PUBLIC"."sys_flyway_schema_history"("success" NULLS FIRST);
CREATE CACHED TABLE "PUBLIC"."SAMPLE_NOTE"(
    "ID" BIGINT NOT NULL,
    "CONTENT" CHARACTER VARYING(255) NOT NULL
);
ALTER TABLE "PUBLIC"."SAMPLE_NOTE" ADD CONSTRAINT "PUBLIC"."CONSTRAINT_8" PRIMARY KEY("ID");
INSERT INTO "PUBLIC"."SAMPLE_NOTE" VALUES
(1, 'before upgrade');
