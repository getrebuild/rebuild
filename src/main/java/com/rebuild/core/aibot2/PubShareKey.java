/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2;

import cn.devezhao.persist4j.engine.ID;
import com.rebuild.utils.AES;

/**
 * 公开会话分享 key（无状态，chatid + 签发时间加密，30 天有效）
 *
 * @author RB
 */
public class PubShareKey {

    private static final long EXPIRE_SECONDS = 30 * 24 * 3600L;

    /**
     * @param chatid
     * @return
     */
    public static String make(ID chatid) {
        long issuedAt = System.currentTimeMillis() / 1000;
        return AES.encrypt(chatid + "|" + issuedAt).replace('+', '-').replace('/', '_').replace("=", "");
    }

    /**
     * @param key
     * @return 会话 ID，无效或已过期返回 null
     */
    public static ID parse(String key) {
        if (key == null) return null;

        String plain = AES.decryptQuietly(key.replace('-', '+').replace('_', '/'));
        if (plain == null) return null;

        String[] parts = plain.split("\\|");
        if (parts.length != 2 || !ID.isId(parts[0])) return null;

        long issuedAt;
        try {
            issuedAt = Long.parseLong(parts[1]);
        } catch (NumberFormatException ex) {
            return null;
        }

        if (System.currentTimeMillis() / 1000 - issuedAt > EXPIRE_SECONDS) return null;
        return ID.valueOf(parts[0]);
    }
}
