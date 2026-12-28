/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.web;

import cn.devezhao.commons.CalendarUtils;
import cn.devezhao.commons.CodecUtils;
import cn.devezhao.commons.web.ServletUtils;
import cn.devezhao.persist4j.engine.ID;
import com.rebuild.api.RespBody;
import com.rebuild.core.Application;
import com.rebuild.core.DefinedException;
import com.rebuild.core.ServerStatus;
import com.rebuild.core.UserContextHolder;
import com.rebuild.core.aibot2.AibotContextHolder;
import com.rebuild.core.aibot2.Config;
import com.rebuild.core.cache.CommonsCache;
import com.rebuild.core.privileges.UserHelper;
import com.rebuild.core.privileges.UserService;
import com.rebuild.core.privileges.bizz.ZeroEntry;
import com.rebuild.core.support.CommonsLog;
import com.rebuild.core.support.ConfigurationItem;
import com.rebuild.core.support.License;
import com.rebuild.core.support.RbvFunction;
import com.rebuild.core.support.RebuildConfiguration;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.core.support.setup.InstallState;
import com.rebuild.utils.AppUtils;
import com.rebuild.web.admin.ProtectedAdmin;
import com.rebuild.web.user.signup.LoginController;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.StringUtils;
import org.apache.commons.lang3.BooleanUtils;
import org.springframework.core.NamedThreadLocal;
import org.springframework.http.HttpStatus;
import org.springframework.util.MimeType;
import org.springframework.util.MimeTypeUtils;
import org.springframework.web.servlet.AsyncHandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import static com.rebuild.core.support.i18n.Language.L;
import static com.rebuild.web.commons.UseThemeController.THEMES_COLORS;

/**
 * 请求拦截
 * - 检查授权
 * - 设置前端页面公用变量
 * - 设置请求用户、语言（线程量）
 *
 * @author Zhao Fangfang
 * @since 2.0
 */
@Slf4j
public class RebuildWebInterceptor implements AsyncHandlerInterceptor, InstallState {

    private static final ThreadLocal<RequestEntry> REQUEST_ENTRY = new NamedThreadLocal<>("RequestEntry");

    private static final int CODE_STARTING = 600;
    private static final int CODE_MAINTAIN = 602;
    private static final int CODE_UNSAFE_USE = 603;
    private static final int CODE_BLOCKED = 604;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        response.addHeader("X-RB-Server", ServerStatus.STARTUP_ONCE + "/" + Application.BUILD);

        if (!Application.isStateLoaded()) {
            throw new DefinedException(CODE_STARTING, "Please wait while REBUILD starting up ...");
        } else {
            if (System.getProperty("BLOCKED45") != null) {
                throw new DefinedException(CODE_BLOCKED, "Your REBUILD authorization is temporarily unavailable.");
            }
        }

        final String ipAddr = ServletUtils.getRemoteAddr(request);
        UserContextHolder.setReqip(ipAddr);
        final String locale = detectLocale(request, response);
        UserContextHolder.setLocale(locale);

        final RequestEntry re = new RequestEntry(request, locale, ipAddr);
        String rr;
        if ((rr = request.getHeader("X-ReqRandom")) != null) {
            final String key = "REQ_REENTER:" + re.getRequestUriWithQuery() + rr;
            Object e = Application.getCommonsCache().getx(key);
            if (e != null) {
                log.warn("Re-entry detected {}:{}", e, re);
                return false;
            } else {
                Application.getCommonsCache().putx(key, System.currentTimeMillis(), 301);
            }
        }

        REQUEST_ENTRY.set(re);

        // Lang
        request.setAttribute(WebConstants.LOCALE, re.getLocale());
        request.setAttribute(WebConstants.$BUNDLE, Application.getLanguage().getBundle(re.getLocale()));

        if (re.isHtmlRequest()) {
            // v4.1 theme
            String theme = (String) ServletUtils.getSessionAttribute(request, LoginController.SK_USER_THEME);
            if (theme != null) {
                if (re.getRequestUri().contains("/admin/") || re.getRequestUri().contains("/admin-")) {
                    theme = "default";
                }
                theme = THEMES_COLORS.get(theme);
                if (theme != null) request.setAttribute(WebConstants.THEME_COLOR, theme);
            }
            // v4.2 watermark
            if (RebuildConfiguration.getBool(ConfigurationItem.MarkWatermark)) {
                String wt = AppUtils.getWatermarkText(re.getRequestUser(), null);
                if (wt != null) request.setAttribute("markWatermarkText", wt);
            }
            // v4.6 AI 入口可用性
            if (re.getRequestUser() != null) {
                request.setAttribute("_AllowUseAiBot",
                        !License.isCommercial() || Config.getAvailableAiBot(re.getRequestUser()) != null);
            }
            // v4.6 全新界面风格
            String defaultTheme = RebuildConfiguration.get(ConfigurationItem.DefaultTheme);
            boolean useRex46Light = "rex46-light".equals(defaultTheme);
            boolean useRex46 = "rex46".equals(defaultTheme) || useRex46Light;
            if (!useRex46 && (re.getRequestUri().contains("/admin"))) useRex46 = true;
            request.setAttribute("UseRex46Style", useRex46);
            request.setAttribute("UseRex46LightStyle", useRex46Light);
        }

        // 去除矩阵参数（如 `;jsessionid=xxx`、`%3B`），避免 `/admin;/systems` 绕过二次验证
        // 解码前先去除一次：容器按原始 URI 去除矩阵参数，先解码会把 `;%2Ferror` 变成 `/error` 而被视为免登录
        final String requestUri = CodecUtils.urlDecode(re.getRequestUri().replaceAll(";[^/]*", "")).replaceAll(";[^/]*", "");

        // 服务暂不可用
        if (!Application.isStateReady()) {
            final boolean isError = requestUri.endsWith("/error") || requestUri.contains("/error/");

            // 已安装
            if (checkInstalled()) {
                log.error("Server Unavailable : {}", re);

                if (isError) {
                    return true;
                } else {
                    sendRedirect(response, "/error/server-status", null);
                    return false;
                }
            }
            // 未安装
            else if (!(requestUri.contains("/setup/") || requestUri.contains("/filex/") || requestUri.contains("/commons/theme/") || requestUri.contains("/commons/frontjs/") || isError)) {
                sendRedirect(response, "/setup/install", null);
                return false;
            } else {
                return true;
            }
        }

        final ID requestUser = re.getRequestUser();

        boolean skipCheckSafeUse;

        // 用户验证
        if (requestUser != null) {

            // 管理中心二次验证
            if (requestUri.contains("/admin/")) {
                if (AppUtils.isAdminVerified(request)) {
                    if (re.isHtmlRequest() && !ProtectedAdmin.allow(requestUri, requestUser)) {
                        // v4.2 特殊处理[通用配置]
                        if (!requestUri.contains("/admin/systems")) {
                            response.sendError(HttpStatus.FORBIDDEN.value());
                            return false;
                        }
                    }
                } else {
                    if (re.isHtmlRequest()) {
                        sendRedirect(response, "/user/admin-verify", re.getRequestUriWithQuery());
                    } else {
                        response.sendError(HttpStatus.FORBIDDEN.value());
                    }
                    return false;
                }

                // v3.9
                if (UserService.ADMIN_USER.equals(requestUser)) request.setAttribute("IsSuperAdmin", true);
            }

            UserContextHolder.setUser(requestUser);

            // User
            request.setAttribute(WebConstants.$USER, Application.getUserStore().getUser(requestUser));

            boolean isSecurityEnhanced = RebuildConfiguration.getBool(ConfigurationItem.SecurityEnhanced);

            if (re.isHtmlRequest()) {
                // Last active
                Application.getSessionStore().storeLastActive(requestUser, request, null);

                // Nav collapsed
                String sidebarCollapsed = ServletUtils.readCookie(request, "rb.sidebarCollapsed");
                String sideCollapsedClazz = BooleanUtils.toBoolean(sidebarCollapsed) ? "rb-collapsible-sidebar-collapsed" : "";
                // Aside collapsed
                if (!(requestUri.contains("/admin/") || requestUri.contains("/setup/"))) {
                    String asideCollapsed = ServletUtils.readCookie(request, "rb.asideCollapsed");
                    if ("false".equals(asideCollapsed));
                    else sideCollapsedClazz += " rb-aside-collapsed";
                }
                request.setAttribute("sideCollapsedClazz", sideCollapsedClazz);

                request.setAttribute(ZeroEntry.AllowCustomNav.name(),
                        Application.getPrivilegesManager().allow(requestUser, ZeroEntry.AllowCustomNav));

                // v3.6-b5
                if (isSecurityEnhanced) {
                    CommonsLog.createLog(CommonsLog.TYPE_ACCESS, requestUser, null, requestUri);
                }
            }

            // 非增强安全超管可访问
            if (isSecurityEnhanced) skipCheckSafeUse = false;
            else skipCheckSafeUse = UserHelper.isSuperAdmin(requestUser);

        } else if (!isIgnoreAuth(requestUri)) {
            // 独立验证逻辑
            if (requestUri.contains("/filex/")) {
                if (requestUri.contains("../") || requestUri.contains("/..")) {
                    // @see CommonsUtils#checkSafeFilePath
                } else if (requestUri.contains("/filex/editor")) {
                    // 这个需要登录
                } else {
                    return true;
                }
            }

            log.warn("Unauthorized access {}", RebuildWebConfigurer.getRequestUrls(request));

            if (re.isHtmlRequest()) {
                sendRedirect(response, "/user/login", re.getRequestUriWithQuery());
            } else {
                response.sendError(HttpStatus.UNAUTHORIZED.value());
            }

            return false;
        } else {
            skipCheckSafeUse = true;
        }

        if (!skipCheckSafeUse) checkSafeUse(ipAddr, re.getRequestUri());

        if (!checkUnsupportedFeature(request, response, re, requestUri)) return false;

        return true;
    }

    /**
     * 免费版不支持的功能入口统一拦截
     *
     * @return false 已输出不支持提示
     */
    private boolean checkUnsupportedFeature(HttpServletRequest request, HttpServletResponse response,
                                            RequestEntry re, String requestUri) throws Exception {
        if (License.isCommercial()) return true;

        boolean rexAiWorkbench = requestUri.equals("/admin/aibot2") || requestUri.startsWith("/admin/aibot2/");
        if (!rexAiWorkbench
                || requestUri.equals("/admin/aibot2/overview")
                || requestUri.equals("/admin/aibot2/overview/")) {
            return true;
        }

        String rexError = L("免费版不支持%s功能 [(查看详情)](https://getrebuild.com/docs/rbv-features)", " Rex AI 工作台");
        if (re.isHtmlRequest()) {
            request.getRequestDispatcher("/error/error?msg=" + CodecUtils.urlEncode(rexError)).forward(request, response);
        } else {
            ServletUtils.writeJson(response, RespBody.error(rexError).toJSONString());
        }
        return false;
    }

    @Override
    public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler, ModelAndView modelAndView) {
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        RequestEntry re = REQUEST_ENTRY.get();
        REQUEST_ENTRY.remove();

        // 打印处理时间
        long time = re == null ? 0 : (System.currentTimeMillis() - re.getRequestTime());
        if (time > 1500) {
            log.warn("Method handling time {} ms. Request URL(s) {}", time, RebuildWebConfigurer.getRequestUrls(request));
        }

        // 清理用户
        UserContextHolder.clear();
        AibotContextHolder.clear();
    }

    private String detectLocale(HttpServletRequest request, HttpServletResponse response) {
        String rbmobLocale = request.getHeader(AppUtils.HF_LOCALE);
        if (rbmobLocale != null) return rbmobLocale;

        // 0. Session
        String useLocale = (String) ServletUtils.getSessionAttribute(request, AppUtils.SK_LOCALE);

        String urlLocale = request.getParameter("locale");
        if (StringUtils.isNotBlank(urlLocale) && !urlLocale.equals(useLocale)) {
            urlLocale = Application.getLanguage().isAvailable(urlLocale);

            if (urlLocale != null) {
                useLocale = urlLocale;

                ServletUtils.setSessionAttribute(request, AppUtils.SK_LOCALE, useLocale);
                ServletUtils.addCookie(response, AppUtils.CK_LOCALE, useLocale,
                        CommonsCache.TS_DAY * 90, null, StringUtils.defaultIfBlank(AppUtils.getContextPath(), "/"));

                if (Application.devMode()) Application.getLanguage().refresh();
            }
        }
        if (useLocale != null) return useLocale;

        // 1. Cookie
        useLocale = ServletUtils.readCookie(request, AppUtils.CK_LOCALE);
        if (useLocale == null) {
            // 2. User-Local
            useLocale = request.getLocale().toString();
        }

        // 3. Default
        if ((useLocale = Application.getLanguage().isAvailable(useLocale)) == null) {
            useLocale = RebuildConfiguration.get(ConfigurationItem.DefaultLanguage);
        }

        ServletUtils.setSessionAttribute(request, AppUtils.SK_LOCALE, useLocale);
        return useLocale;
    }

    private boolean isIgnoreAuth(String requestUri) {
        requestUri = CodecUtils.urlDecode(requestUri);
        if (requestUri.contains("../") || requestUri.contains("/..")) return false;
        if (requestUri.contains("/user/") && !requestUri.contains("/user/admin")) return true;

        requestUri = requestUri.replaceFirst(AppUtils.getContextPath(), "");

        return requestUri.length() < 3
                || requestUri.endsWith("/error") || requestUri.contains("/error/")
                || requestUri.endsWith("/logout")
                || requestUri.startsWith("/f/")
                || requestUri.startsWith("/s/")
                || requestUri.startsWith("/gw/")
                || requestUri.startsWith("/setup/")
                || requestUri.startsWith("/language/")
                || requestUri.startsWith("/commons/announcements")
                || requestUri.startsWith("/commons/url-safe")
                || requestUri.startsWith("/commons/barcode/render")
                || requestUri.startsWith("/commons/theme/")
                || requestUri.startsWith("/account/user-avatar/")
                || requestUri.startsWith("/rbmob/env")
                || requestUri.startsWith("/apps-download")
                || requestUri.startsWith("/apiman/")
                || requestUri.startsWith("/commons/frontjs/use-frontjs")
                || requestUri.startsWith("/commons/file-preview")
                || requestUri.endsWith("/commons/file-editor-save")
                || requestUri.endsWith("/dashboard/chart-data")
                || requestUri.startsWith("/aibot/pub/")
                || requestUri.equals("/aibot/chat")
                || requestUri.startsWith("/pages/minapp/")
                ;
    }

    private void sendRedirect(HttpServletResponse response, String url, String nexturl) {
        String redirectUrl = AppUtils.getContextPath(url);
        if (nexturl != null) redirectUrl += "?nexturl=" + CodecUtils.urlEncode(nexturl);

        AppUtils.sendRedirect(response, redirectUrl);
    }

    private void checkSafeUse(String ipAddr, String requestUri) throws DefinedException {
        if ("localhost".equals(ipAddr) || "127.0.0.1".equals(ipAddr)) {
            log.debug("Allowing localhost/127.0.0.1 access : {}", requestUri);
            return;
        }

        boolean allowIp = RbvFunction.call().checkIp(ipAddr);
        if (!allowIp) {
            throw new DefinedException(CODE_UNSAFE_USE, Language.L("你的 IP 地址不在允许范围内"));
        }
        boolean allowTime = RbvFunction.call().checkTime(CalendarUtils.now());
        if (!allowTime) {
            throw new DefinedException(CODE_UNSAFE_USE, Language.L("当前时间不允许使用"));
        }
    }

    @Getter
    static class RequestEntry {
        final long requestTime;
        final String requestUri;
        final String requestUriWithQuery;
        final ID requestUser;
        final String locale;
        final String ipAddr;
        transient HttpServletRequest request;

        RequestEntry(HttpServletRequest request, String locale, String ipAddr) {
            this.requestTime = System.currentTimeMillis();
            this.requestUri = request.getRequestURI();
            this.requestUriWithQuery = this.requestUri + (request.getQueryString() == null ? "" : "?" + request.getQueryString());
            this.requestUser = AppUtils.getRequestUser(request, true);
            this.locale = locale;
            this.ipAddr = ipAddr;
            this.request = request;
        }

        /**
         * 是否网页
         */
        boolean isHtmlRequest() {
            if (ServletUtils.isAjaxRequest(request)
                    || requestUri.contains("/assets/")
                    || requestUri.contains("/commons/frontjs/")
                    || requestUri.contains("/commons/theme/")
                    || requestUri.contains("/filex/download/")
                    || requestUri.startsWith("/filex/img/")) {
                return false;
            }

            try {
                String accept = StringUtils.defaultIfBlank(
                        request.getHeader("Accept"), MimeTypeUtils.TEXT_HTML_VALUE).split("[,;]")[0];
                if (MimeTypeUtils.ALL_VALUE.equals(accept) || MimeTypeUtils.TEXT_HTML_VALUE.equals(accept)) return true;

                MimeType mimeType = MimeTypeUtils.parseMimeType(accept);
                return MimeTypeUtils.TEXT_HTML.equals(mimeType);
            } catch (Exception ignored) {
                return false;
            }
        }

        @Override
        public String toString() {
            return requestUriWithQuery;
        }
    }
}
