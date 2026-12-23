/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.api.user;

import cn.devezhao.commons.EncryptUtils;
import cn.devezhao.persist4j.engine.ID;
import com.rebuild.core.Application;
import com.rebuild.core.cache.CommonsCache;
import com.rebuild.core.privileges.UserService;
import com.rebuild.core.support.KVStorage;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.ObjectUtils;
import org.apache.commons.lang.StringUtils;
import org.springframework.util.Assert;

/**
 * Token 统一管理
 *
 * @author devezhao
 * @since 2020/3/11
 */
@Slf4j
public class AuthTokenManager {

    /**
     * 可刷新、有效期自定义
     */
    public static final String TYPE_ACCESS_TOKEN = "RBAT";

    /**
     * 不可刷新、有效期自定义
     */
    public static final String TYPE_CSRF_TOKEN = "RBCT";

    /**
     * 不可刷新、有效期 1m、一次性使用
     */
    public static final String TYPE_ONCE_TOKEN = "RBOT";

    // 3d
    private static final int ACCESSTOKEN_EXPIRES = CommonsCache.TS_HOUR * 24 * 3;

    private static final String TOKEN_PREFIX = "TOKEN:";

    // v4.5 个人秘钥
    public static final String AK_PREFIX = "rbk-";
    public static final String KEY_AK = "MCPAK.";
    public static final String KEY_REV = "MCPAK_REV.";

    /**
     * 生成 Token
     *
     * @param user
     * @param seconds
     * @param type
     * @return
     */
    protected static String generateToken(ID user, int seconds, String type) {
        return generateToken(user, seconds, type, null);
    }

    /**
     * @param user
     * @param seconds
     * @param type
     * @param bindIp
     * @return
     */
    protected static String generateToken(ID user, int seconds, String type, String bindIp) {
        // Type,User,Time,Version[,BindIp]
        String desc = String.format("%s,%s,%d,v2%s",
                ObjectUtils.defaultIfNull(type, TYPE_ACCESS_TOKEN),
                ObjectUtils.defaultIfNull(user, UserService.SYSTEM_USER),
                System.nanoTime(),
                StringUtils.isNotBlank(bindIp) ? "," + bindIp : "");
        String token = EncryptUtils.toSHA1Hex(desc);

        Application.getCommonsCache().put(TOKEN_PREFIX + token, desc, seconds);
        return token;
    }

    /**
     * @param user
     * @return
     * @see #TYPE_ACCESS_TOKEN
     */
    public static String generateAccessToken(ID user) {
        Assert.notNull(user, "[user] cannot be null");
        return generateToken(user, ACCESSTOKEN_EXPIRES, TYPE_ACCESS_TOKEN);
    }

    /**
     * 生成绑定 IP 的访问 Token（不可刷新、非签发 IP 访问无效）
     *
     * @param user
     * @param bindIp
     * @param seconds
     * @return
     */
    public static String generateAccessToken(ID user, String bindIp, int seconds) {
        Assert.notNull(user, "[user] cannot be null");
        Assert.hasText(bindIp, "[bindIp] cannot be blank");
        return generateToken(user, seconds, TYPE_ACCESS_TOKEN, bindIp);
    }

    /**
     * 吊销 Token 使其立即失效
     *
     * @param token
     * @see #TYPE_ACCESS_TOKEN
     */
    public static void revokeToken(String token) {
        if (token == null) return;
        Application.getCommonsCache().evict(TOKEN_PREFIX + token);
    }

    /**
     * @return
     * @see #TYPE_CSRF_TOKEN
     */
    public static String generateCsrfToken() {
        return generateCsrfToken(CommonsCache.TS_MINTE * 30, null);
    }

    /**
     * @param seconds
     * @return
     * @see #TYPE_CSRF_TOKEN
     */
    public static String generateCsrfToken(int seconds) {
        return generateCsrfToken(seconds, null);
    }

    /**
     * @param seconds
     * @param user
     * @see #TYPE_CSRF_TOKEN
     * @return
     */
    public static String generateCsrfToken(int seconds, ID user) {
        return generateToken(user, seconds, TYPE_CSRF_TOKEN);
    }

    /**
     * @param user
     * @return
     * @see #TYPE_ONCE_TOKEN
     */
    public static String generateOnceToken(ID user) {
        return generateToken(user, CommonsCache.TS_MINTE, TYPE_ONCE_TOKEN);
    }

    /**
     * 验证 Token
     *
     * @param token
     * @return
     */
    public static ID verifyToken(String token) {
        return verifyToken(token, null, Boolean.FALSE, Boolean.FALSE);
    }

    /**
     * 验证 Token
     *
     * @param token
     * @param verifyAfterDestroy
     * @param verifyAfterRefresh
     * @return
     */
    public static ID verifyToken(String token, boolean verifyAfterDestroy, boolean verifyAfterRefresh) {
        return verifyToken(token, null, verifyAfterDestroy, verifyAfterRefresh);
    }

    /**
     * 验证 Token（绑定 IP 的 Token 须由签发 IP 访问）
     *
     * @param token
     * @param remoteIp
     * @param refreshToken
     * @return
     */
    public static ID verifyToken(String token, String remoteIp, boolean refreshToken) {
        return verifyToken(token, remoteIp, Boolean.FALSE, refreshToken);
    }

    /**
     * @param token
     * @param remoteIp
     * @param verifyAfterDestroy
     * @param verifyAfterRefresh
     * @return
     */
    private static ID verifyToken(String token, String remoteIp, boolean verifyAfterDestroy, boolean verifyAfterRefresh) {
        Assert.notNull(token, "[token] cannot be null");
        String desc = Application.getCommonsCache().get(TOKEN_PREFIX + token);
        if (desc == null) return null;

        String[] descs = desc.split(",");
        boolean ipBound = descs.length > 4 && StringUtils.isNotBlank(descs[4]);

        if (TYPE_ONCE_TOKEN.equals(descs[0])) {
            verifyAfterDestroy = true;
        }

        if (verifyAfterDestroy) {
            log.debug("Destroyed token ({}) : {}", descs[0], token);
            Application.getCommonsCache().evict(TOKEN_PREFIX + token);
            verifyAfterRefresh = false;
        }

        if (ipBound && (StringUtils.isBlank(remoteIp) || !remoteIp.equals(descs[4]))) {
            return null;
        }

        if (verifyAfterRefresh && TYPE_ACCESS_TOKEN.equals(descs[0]) && !ipBound) {
            Application.getCommonsCache().put(TOKEN_PREFIX + token, desc, ACCESSTOKEN_EXPIRES);
        }

        return ID.valueOf(descs[1]);
    }

    /**
     * 验证个人秘钥
     *
     * @param ak
     * @return null or UserID
     */
    public static ID verifyAccessKey(String ak) {
        if (ak == null || !ak.startsWith(AK_PREFIX)) return null;
        String userId = KVStorage.getCustomValue(KEY_REV + EncryptUtils.toSHA256Hex(ak));
        return ID.isId(userId) ? ID.valueOf(userId) : null;
    }
}
