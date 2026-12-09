/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.support;

import com.rebuild.utils.AES;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

/**
 * AI 密钥加密存取（system_config 的 AibotDSSecret 及 aibot_config.config JSON 中的同名键）
 *
 * 密文格式 `AES:<base64>`，读取时以 AES: 前缀识别，无前缀视为明文（兼容存量数据）。
 * 跨环境 -Drbpass 不一致时解密失败回退 null，AI 视为未配置。
 *
 * @author devezhao
 * @since 2026/12/02
 */
@Slf4j
public class AibotSecretCipher {

    /**
     * 密文前缀（AES 输出为 Base64，不含冒号）
     */
    public static final String PREFIX = "AES:";

    protected AibotSecretCipher() {
    }

    /**
     * 是否为密文（aes: 前缀）
     *
     * @param value
     * @return
     */
    public static boolean isCipher(String value) {
        return value != null && value.startsWith(PREFIX);
    }

    /**
     * 明文加密，空值或已是密文则原样返回（幂等）
     *
     * @param value
     * @return
     */
    public static String encryptIfPlain(String value) {
        if (StringUtils.isBlank(value) || isCipher(value)) return value;
        return PREFIX + AES.encrypt(value);
    }

    /**
     * 密文解密，非密文原样返回；解密失败返回 null（如跨环境密钥不一致）
     *
     * @param value
     * @return
     */
    public static String decryptIfCipher(String value) {
        if (StringUtils.isBlank(value) || !isCipher(value)) return value;

        String plain = AES.decryptQuietly(value.substring(PREFIX.length()));
        if (StringUtils.isBlank(plain)) {
            log.warn("Error decrypting aibot secret, treat as unset (check -Drbpass)");
            return null;
        }
        return plain;
    }
}
