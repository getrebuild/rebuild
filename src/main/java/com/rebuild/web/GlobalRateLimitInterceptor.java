/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.web;

import cn.devezhao.commons.CodecUtils;
import cn.devezhao.commons.web.ServletUtils;
import cn.devezhao.persist4j.engine.ID;
import com.rebuild.api.RespBody;
import com.rebuild.core.Application;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.utils.AppUtils;
import com.rebuild.core.support.RateLimiters;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang.StringUtils;
import org.springframework.web.servlet.HandlerInterceptor;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

/**
 * 全站访问频率限制
 *
 * @author ZHAO
 * @since 4.6
 */
@Slf4j
public class GlobalRateLimitInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        if (!Application.isStateReady()) return true;

        final String ipAddr = ServletUtils.getRemoteAddr(request);
        boolean overLimit = RateLimiters.GLOBAL_4IP.overLimitWhenIncremented("ip:" + ipAddr);

        ID user = null;
        if (!overLimit) {
            try {
                user = AppUtils.getRequestUser(request, false);
                if (user == null && request.getRequestURI().contains("/gw/mcp/")) {
                    user = AppUtils.getRequestUserViaAk(request, true);
                }
            } catch (Exception ex) {
                log.debug("Cannot resolve request user : {}", ex.toString());
            }
            if (user != null) {
                overLimit = RateLimiters.GLOBAL_4USER.overLimitWhenIncremented("user:" + user.toLiteral());
            }
        }
        if (!overLimit) return true;

        final String msg = Language.L("请求过于频繁，请稍后重试");
        log.warn("Request frequency exceeded, IP: {}, User: {}, URL: {}",
                ipAddr, user == null ? "-" : user.toLiteral(), request.getRequestURI());

        response.setHeader("Retry-After", "60");
        response.setStatus(429);
        if (isJsonRequest(request)) {
            ServletUtils.writeJson(response, RespBody.error(msg, 429).toJSONString());
        } else {
            request.getRequestDispatcher("/error/error?msg=" + CodecUtils.urlEncode(msg))
                    .forward(request, response);
        }
        return false;
    }

    private boolean isJsonRequest(HttpServletRequest request) {
        if (ServletUtils.isAjaxRequest(request)) return true;

        String uri = request.getRequestURI().replaceFirst(AppUtils.getContextPath(), "");
        if (uri.startsWith("/gw/")) return true;

        String accept = StringUtils.defaultString(request.getHeader("Accept"));
        return !accept.contains("text/html");
    }
}
