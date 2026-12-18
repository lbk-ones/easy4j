package easy4j.module.sauth.login;

import easy4j.infra.dbaccess.dll.DDLField;
import easy4j.infra.dbaccess.dll.DDLTable;
import easy4j.infra.dbaccess.dll.idx.DDLIndex;
import lombok.Getter;
import lombok.Setter;


/**
 * 主库中的一次性挑战、邮箱口令及限流记录。主键不包含地址、用户标识或答案原文。
 * 过期记录不再参与校验，签发时分批触发清理。
 */
@Getter
@Setter
@DDLTable(tableName = "sys_sec_login_proof", comment = "登录临时验证", indexes = {
        @DDLIndex(name = "ix_sec_proof_exp", keys = "expires_at")
})
public class LoginProof {
    @DDLField(name = "proof_key", dataLength = 64, isPrimary = true)
    private String proofKey;
    @DDLField(name = "answer_hash", dataLength = 64)
    private String answerHash;
    @DDLField(name = "slider_target")
    private Integer sliderTarget;
    @DDLField(name = "expires_at", isNotNull = true)
    private Long expiresAt;
}
