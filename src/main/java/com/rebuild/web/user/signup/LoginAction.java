/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.web.user.signup;

import cn.devezhao.commons.CalendarUtils;
import cn.devezhao.commons.CodecUtils;
import cn.devezhao.commons.EncryptUtils;
import cn.devezhao.commons.ObjectUtils;
import cn.devezhao.commons.web.ServletUtils;
import cn.devezhao.commons.web.WebUtils;
import cn.devezhao.persist4j.Record;
import cn.devezhao.persist4j.engine.ID;
import com.rebuild.api.user.AuthTokenManager;
import com.rebuild.core.Application;
import com.rebuild.core.cache.CommonsCache;
import com.rebuild.core.metadata.EntityHelper;
import com.rebuild.core.metadata.MetadataSorter;
import com.rebuild.core.privileges.UserHelper;
import com.rebuild.core.privileges.UserService;
import com.rebuild.core.privileges.bizz.User;
import com.rebuild.core.support.CommandArgs;
import com.rebuild.core.support.KVStorage;
import com.rebuild.core.support.License;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.core.support.setup.Installer;
import com.rebuild.core.support.task.TaskExecutors;
import com.rebuild.web.BaseController;
import com.rebuild.web.user.UserAvatar;
import eu.bitwalker.useragentutils.OperatingSystem;
import eu.bitwalker.useragentutils.UserAgent;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.StringUtils;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;

import static com.rebuild.core.cache.CacheTemplate.TS_HOUR;

/**
 * @author devezhao
 * @since 2022/3/4
 */
@Slf4j
public class LoginAction extends BaseController {

    public static final String CK_AUTOLOGIN = "rb.alt";

    public static final String SK_USER_THEME = "currentUseTheme";

    protected static final String SK_NEED_VCODE = "needLoginVCode";

    private static final String SK_SHOW_TOUR = "showStartTour";
    private static final String SK_SHOW_REXGUIDE = "showStartRexGuide";

    public static final String SK_TEMP_AUTH = "rbTempAuth";

    protected static final String PREFIX_2FA = "2FA:";
    protected static final String PREFIX_ALT = "ALT:";

    public static final String CK_PASSWD_GRANT = "PasswdExpiredGrant:";

    /**
     * 写入自动登录 Cookie
     *
     * @param response
     * @param altToken
     */
    public static void addAutoLoginCookie(HttpServletResponse response, String altToken) {
        writeAutoLoginCookie(response, altToken, CommonsCache.TS_DAY * 14);
    }

    /**
     * 移除自动登录 Cookie
     *
     * @param response
     */
    public static void removeAutoLoginCookie(HttpServletResponse response) {
        writeAutoLoginCookie(response, "", 0);
    }

    /**
     * 手拼 Set-Cookie 头写入
     *
     * @param response
     * @param value
     * @param maxAge 秒，0 表示删除
     */
    private static void writeAutoLoginCookie(HttpServletResponse response, String value, int maxAge) {
        String sb = CK_AUTOLOGIN + '=' + CodecUtils.urlEncode(value) +
                "; Path=/" +
                "; Max-Age=" + maxAge +
                "; HttpOnly" +
                "; SameSite=Lax";
        response.addHeader("Set-Cookie", sb);
    }

    /**
     * 全新安装（无业务实体）需要进入安装引导页
     *
     * @param user
     * @return
     */
    protected static boolean isOnboardingPending(ID user) {
        if (user == null || !UserHelper.isAdmin(user)) return false;
        if (Application.getCommonsCache().getx(Installer.CK_ONBOARDING) == null) return false;
        return MetadataSorter.sortEntities(null, false, false).length == 0;
    }

    /**
     * @param request
     * @param response
     * @param user
     * @param autoLogin
     * @return
     */
    protected Integer loginSuccessed(HttpServletRequest request, HttpServletResponse response, ID user, boolean autoLogin) {
        return loginSuccessed(request, response, user, autoLogin, false);
    }

    /**
     * @param request
     * @param response
     * @param user
     * @return
     */
    protected Map<String, Object> loginSuccessedH5(HttpServletRequest request, HttpServletResponse response, ID user) {
        Map<String, Object> resMap = new HashMap<>();

        Integer ed = loginSuccessed(request, response, user, false, true);
        if (ed != null) resMap.put("passwdExpiredDays", ed);

        String authToken = AuthTokenManager.generateAccessToken(user);
        resMap.put("authToken", authToken);

        request.getSession().invalidate();
        return resMap;
    }

    /**
     * 登录成功
     *
     * @param request
     * @param response
     * @param user
     * @param autoLogin
     * @param fromH5
     * @return 密码过期时间（如有）
     */
    private Integer loginSuccessed(HttpServletRequest request, HttpServletResponse response, ID user, boolean autoLogin, boolean fromH5) {
        // 自动登录
        if (autoLogin) {
            final String altToken = CodecUtils.randomCode(60);
            Application.getCommonsCache().putx(PREFIX_ALT + altToken, user, CommonsCache.TS_DAY * 14);
            addAutoLoginCookie(response, altToken);
        } else {
            removeAutoLoginCookie(response);
        }

        LoginChannel loginChannel = createLoginLog(request, user, fromH5);

        if (fromH5) {
            Application.getSessionStore().storeLoginSuccessed(user, request, loginChannel);
        } else {
            ServletUtils.setSessionAttribute(request, WebUtils.CURRENT_USER, user);
            ServletUtils.setSessionAttribute(request, SK_USER_THEME, KVStorage.getCustomValue("THEME." + user));
            Application.getSessionStore().storeLoginSuccessed(user, request, loginChannel);

            // 头像缓存
            ServletUtils.setSessionAttribute(request, UserAvatar.SK_DAVATAR, System.currentTimeMillis());

            // TOUR
            Object[] initLoginTimes = Application.createQueryNoFilter(
                    "select count(loginTime) from LoginLog where user = ? and loginTime > '2022-01-01'")
                    .setParameter(1, user)
                    .unique();
            if (ObjectUtils.toLong(initLoginTimes[0]) <= 10 || CommandArgs.getBoolean(CommandArgs._ForceTour)) {
                ServletUtils.setSessionAttribute(request, SK_SHOW_TOUR, Boolean.TRUE);
            }
            // Rex
            Object[] initLoginTimes2 = Application.createQueryNoFilter(
                    "select count(loginTime) from LoginLog where user = ? and loginTime > '2026-12-01'")
                    .setParameter(1, user)
                    .unique();
            if (ObjectUtils.toLong(initLoginTimes2[0]) <= 10 || CommandArgs.getBoolean(CommandArgs._ForceTour)) {
                ServletUtils.setSessionAttribute(request, SK_SHOW_REXGUIDE, Boolean.TRUE);
            }
        }

        // 密码过期剩余时间
        Integer ed = UserService.getPasswdExpiredDayLeft(user);
        if (ed != null && ed <= 14) {
            // 临近过期时发放改密许可标记
            Application.getCommonsCache().putx(CK_PASSWD_GRANT + user, true, TS_HOUR);
            return ed;
        }
        return null;
    }

    /**
     * 检查是否需要修改密码（初始/默认密码），并发放改密许可标记
     *
     * @param user
     * @param resMap
     */
    protected static void checkMustChangePwd(ID user, Map<String, Object> resMap) {
        final String mcpKey = "MustChangePwd:" + user;
        String mcpType = Application.getCommonsCache().get(mcpKey);
        if (mcpType != null) {
            resMap.put("passwdSafeType", mcpType);
            // 发放改密许可标记
            Application.getCommonsCache().putx(CK_PASSWD_GRANT + user, true, TS_HOUR);
        }
    }

    /**
     * 登录日志
     *
     * @param request
     * @param user
     * @param fromH5
     * @return
     */
    private LoginChannel createLoginLog(HttpServletRequest request, ID user, boolean fromH5) {
        final String userAgent = request.getHeader("user-agent");

        String uaSimple;
        LoginChannel loginChannel;
        try {
            UserAgent uaObj = UserAgent.parseUserAgentString(userAgent);
            uaSimple = uaObj.getBrowser().name();
            if (uaObj.getBrowserVersion() != null) {
                String mv = uaObj.getBrowserVersion().getMajorVersion();
                if (!uaSimple.endsWith(mv)) uaSimple += "-" + mv;
            }

            OperatingSystem osObj = uaObj.getOperatingSystem();
            if (osObj != null) {
                uaSimple += " (" + osObj + ")";
            }

            loginChannel = LoginChannel.parse(userAgent, fromH5);
            uaSimple += " [" + loginChannel.name() + "]";
            if (request.getAttribute(SK_TEMP_AUTH) != null) uaSimple += " [TempAuth]";

        } catch (Exception ex) {
            log.warn("Unknown user-agent : {}", userAgent);

            uaSimple = "UNKNOW";
            loginChannel = LoginChannel.PC_WEB;
        }

        final String ipAddr = StringUtils.defaultString(ServletUtils.getRemoteAddr(request), "127.0.0.1");
        final String reqUrl = request.getRequestURL() == null ? "" : request.getRequestURL().toString();

        final Record lgLog = EntityHelper.forNew(EntityHelper.LoginLog, UserService.SYSTEM_USER);
        lgLog.setID("user", user);
        lgLog.setString("ipAddr", ipAddr);
        lgLog.setString("userAgent", uaSimple);
        lgLog.setDate("loginTime", CalendarUtils.now());

        TaskExecutors.queue(() -> {
            Application.getCommonsService().create(lgLog);

            User u = Application.getUserStore().getUser(user);
            String uid = StringUtils.defaultString(u.getEmail(), u.getName());
            if (uid == null) uid = user.toLiteral();

            String uaUrl = String.format("api/authority/user/echo?user=%s&ip=%s&ua=%s&source=%s",
                    CodecUtils.base64UrlEncode(uid), ipAddr, CodecUtils.urlEncode(userAgent),
                    CodecUtils.base64UrlEncode(reqUrl));
            License.siteApiNoCache(uaUrl);
        });

        return loginChannel;
    }

    // --

    /**
     * 检查用户登录
     *
     * @param user
     * @param password
     * @return 返回 null 表示成功
     */
    public static String checkUser(String user, String password) {
        if (!Application.getUserStore().existsUser(user)) {
            return Language.L("用户名或密码错误");
        }

        User loginUser = Application.getUserStore().getUser(user);
        if (!UserHelper.isCanLogin(loginUser.getId())) return Language.L("用户未激活或不允许登录");

        if (checkPassword(user, password)) return null;
        return Language.L("用户名或密码错误");
    }

    /**
     * 验证密码
     *
     * @param userIdent
     * @param passwd2sha
     * @return
     */
    public static boolean checkPassword(Object userIdent, String passwd2sha) {
        Object[] o;
        if (userIdent instanceof ID) {
            o = Application.createQueryNoFilter(
                    "select password from User where userId = ?")
                    .setParameter(1, userIdent)
                    .unique();
        } else {
            o = Application.createQueryNoFilter(
                    "select password from User where loginName = ? or email = ?")
                    .setParameter(1, userIdent)
                    .setParameter(2, userIdent)
                    .unique();
        }

        if (o == null || o[0] == null) return false;

        String salt = "iloverb" + LocalDate.now(ZoneOffset.UTC).format(DateTimeFormatter.BASIC_ISO_DATE);
        String hash = EncryptUtils.toSHA256Hex(o[0].toString() + salt);
        return StringUtils.equals(passwd2sha, hash);
    }
}
