package io.github.lbkones.sauth.login;

import io.github.lbkones.dbaccess.dll.DDLField;
import io.github.lbkones.dbaccess.dll.DDLTable;
import io.github.lbkones.dbaccess.dll.idx.DDLIndex;
import lombok.Getter;
import lombok.Setter;

/**
 * 主库中的一次性图片挑战、邮箱口令或重发间隔记录。
 * 每条记录独立过期，校验时按版本删除，遗留的过期记录由签发流程清理。
 */
@Getter
@Setter
@DDLTable(tableName = "sys_sec_login_proof", comment = "登录临时验证", indexes = {
        @DDLIndex(name = "ix_sec_proof_exp", keys = "expires_at")
})
public class LoginProof {
    /**
     * 用途和业务标识的摘要，避免保存邮箱、账号或挑战编号原文。
     */
    @DDLField(name = "proof_key", dataLength = 64, isPrimary = true)
    private String proofKey;

    /**
     * 绑定主键的答案签名。仅滑块挑战使用空串签名，重发间隔记录留空。
     */
    @DDLField(name = "answer_hash", dataLength = 64)
    private String answerHash;

    /**
     * 滑块中心的目标百分比，未启用滑块时为空。
     */
    @DDLField(name = "slider_target")
    private Integer sliderTarget;

    /**
     * 到期时间的毫秒时间戳，达到该时刻即失效。
     */
    @DDLField(name = "expires_at", isNotNull = true)
    private Long expiresAt;
}
