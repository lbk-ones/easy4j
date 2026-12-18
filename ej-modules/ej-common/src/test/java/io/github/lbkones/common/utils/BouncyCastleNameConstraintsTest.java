package io.github.lbkones.common.utils;

import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralSubtree;
import org.bouncycastle.asn1.x509.NameConstraintValidatorException;
import org.bouncycastle.asn1.x509.PKIXNameConstraintValidator;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 验证 ej-common 实际引入的 BC 证书名称约束校验器。
 * 每次使用独立的内存规则，不注册全局 Provider，也不建立网络连接。
 */
class BouncyCastleNameConstraintsTest {

    /**
     * 排除指定邮件域和 URI 主机时，末尾的根域点不应改变校验结果。
     *
     * @throws NameConstraintValidatorException 规则外的正常名称被错误拒绝时抛出
     */
    @Test
    void rejectsExcludedHostsWithOrWithoutTrailingDot() throws NameConstraintValidatorException {
        var validator = new PKIXNameConstraintValidator();
        int email = GeneralName.rfc822Name;
        int uri = GeneralName.uniformResourceIdentifier;
        validator.addExcludedSubtree(new GeneralSubtree(new GeneralName(email, "blocked.example")));
        validator.addExcludedSubtree(new GeneralSubtree(new GeneralName(uri, "blocked.example")));
        validator.checkExcluded(new GeneralName(email, "user@allowed.example"));
        validator.checkExcluded(new GeneralName(uri, "https://allowed.example/"));

        /*
         * CVE-2026-8763 涉及邮件和 URI 的域名比较。对同一主机的两种写法
         * 分别断言，防止域名尾点绕过本来生效的排除规则。
         */
        for (String host : new String[]{"blocked.example", "blocked.example."}) {
            assertThrows(NameConstraintValidatorException.class,
                    () -> validator.checkExcluded(new GeneralName(email, "user@" + host)));
            assertThrows(NameConstraintValidatorException.class,
                    () -> validator.checkExcluded(new GeneralName(uri, "https://" + host + "/")));
        }
    }
}
