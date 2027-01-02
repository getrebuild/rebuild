/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.web.commons;

import cn.devezhao.commons.RegexUtils;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.rebuild.core.support.ConfigurationItem;
import com.rebuild.core.support.RebuildConfiguration;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.JSONUtils;
import com.rebuild.web.BaseController;
import org.apache.commons.lang.StringUtils;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.servlet.ModelAndView;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;

/**
 * 外部 URL 监测跳转
 *
 * @author Zixin (RB)
 * @since 09/20/2018
 */
@Controller
public class UrlSafe extends BaseController {

    @GetMapping("/commons/url-safe")
    public ModelAndView safeRedirect(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String url = getParameterNotNull(request, "url");
        if (!CommonsUtils.isExternalUrl(url)) url = "http://" + url;

        boolean nosafe = !RegexUtils.isUrl(url);
        if (url.contains(">")) {
            url = url.replace(">", "&gt;");
            nosafe = true;
        }
        if (url.contains("<")) {
            url = url.replace("<", "&lt;");
            nosafe = true;
        }

        if (isTrusted(url)) {
            response.sendRedirect(url);
            return null;
        } else {
            Map<String, Object> map = new HashMap<>();
            map.put("outerUrl", url);
            map.put("nosafe", nosafe);
            return createModelAndView("/common/url-safe", map);
        }
    }

    // --

    private static JSONArray TRUSTED_URLS;

    /**
     * 是否可信 URL
     *
     * @param url
     * @return
     */
    public static boolean isTrusted(String url) {
        if (RebuildConfiguration.getBool(ConfigurationItem.TrustedAllUrl)) return true;

        url = url.split("\\?")[0];
        if (url.startsWith(RebuildConfiguration.getHomeUrl())) return true;

        // 首次加载
        if (TRUSTED_URLS == null) {
            String s = CommonsUtils.getStringOfRes("trusted-urls.json");
            TRUSTED_URLS = JSON.parseArray(StringUtils.defaultIfBlank(s, JSONUtils.EMPTY_ARRAY_STR));
            TRUSTED_URLS.add("getrebuild.com");
        }

        String host;
        try {
            host = new URL(url).getHost();
        } catch (Exception e) {
            return false;
        }
        if (host == null) return false;
        host = host.toLowerCase();

        for (Object t : TRUSTED_URLS) {
            String domain = ((String) t).toLowerCase();
            if (domain.startsWith(".")) domain = domain.substring(1);
            if (host.equals(domain) || host.endsWith("." + domain)) return true;
        }
        return false;
    }
}
