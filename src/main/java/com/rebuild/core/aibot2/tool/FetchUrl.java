/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.utils.JSONUtils;
import com.rebuild.utils.OkHttpUtils;
import lombok.extern.slf4j.Slf4j;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import org.apache.commons.collections4.MapUtils;
import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * @author devezhao
 * @since 2026/7/10
 */
@Slf4j
public class FetchUrl implements Tool {

    @Override
    public boolean isAnonymous() {
        return true;
    }

    @Override
    public boolean isOnDemand() {
        return true;
    }

    private static final int MAX_LEN = 65535;
    private static final int REQ_TIMEOUT = 15;

    private static final Set<String> BLOCKED_HEADERS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "host", "connection", "content-length", "transfer-encoding",
            "authorization", "proxy-authorization", "cookie", "set-cookie",
            "expect", "te", "upgrade", "via")));

    @Override
    public Object tool(String arguments) throws Exception {
        final JSONObject args = JSON.parseObject(arguments);

        String url = args.getString("url");
        if (StringUtils.isBlank(url)) {
            throw new KnownToolException("URL 不能为空");
        }
        HttpUrl targetUrl = ToolHelper.checkUrlSafe(url);

        String method = args.getString("method");
        if (StringUtils.isBlank(method)) method = "GET";
        method = method.toUpperCase();

        Map<String, String> headers = null;
        List<String> ignoredHeaders = null;
        JSONObject headersJson = args.getJSONObject("headers");
        if (MapUtils.isNotEmpty(headersJson)) {
            headers = new HashMap<>();
            for (Map.Entry<String, Object> e : headersJson.entrySet()) {
                String hName = e.getKey();
                if (BLOCKED_HEADERS.contains(hName.toLowerCase())) {
                    log.warn("Blocked unsafe header : {}", hName);
                    if (ignoredHeaders == null) ignoredHeaders = new ArrayList<>();
                    ignoredHeaders.add(hName);
                    continue;
                }
                headers.put(hName, e.getValue() == null ? "" : e.getValue().toString());
            }
        }

        String result;
        OkHttpClient client = ToolHelper.newSafeHttpClient(REQ_TIMEOUT, true);
        if ("POST".equals(method)) {
            String body = args.getString("body");
            Object postData = ObjectUtils.getIfNull(ToolHelper.parseJsonOrRaw(body), "");
            result = OkHttpUtils.post(client, targetUrl, postData, headers);
        } else if ("GET".equals(method)) {
            result = OkHttpUtils.get(client, targetUrl, headers, null);
        } else {
            // JSON 的 enum 已限定 GET/POST，此处为服务端兜底，不能把 PUT/DELETE 静默当 GET 发出
            throw new KnownToolException("不支持的请求方法 (method) : " + method + "，可用值: GET, POST");
        }

        // HTML 默认修剪以节省上下文，pruneHtml=false 可取原始内容
        boolean pruned = false;
        boolean pruneHtml = !args.containsKey("pruneHtml") || args.getBooleanValue("pruneHtml");
        String head = (result.length() > 256 ? result.substring(0, 256) : result).trim().toLowerCase();
        if (pruneHtml && (head.startsWith("<!doctype") || head.startsWith("<html"))) {
            Document doc = Jsoup.parse(result);
            doc.select("script, noscript, link, meta").remove();
            doc.outputSettings(new Document.OutputSettings().prettyPrint(false));
            // script 已移除，此时用正则清注释与空白是安全的
            result = doc.html()
                    .replaceAll("(?s)<!--.*?-->", "")
                    .replaceAll("\\s{2,}", " ");
            pruned = true;
        }

        if (result.length() > MAX_LEN) {
            result = result.substring(0, MAX_LEN) + "\n\n... (truncated, total " + result.length() + " chars)";
        }

        JSONObject ret = JSONUtils.toJSONObject(
                new String[]{"status", "response"},
                new Object[]{"ok", result});
        if (pruned) ret.put("pruned", true);
        if (ignoredHeaders != null) {
            ret.put("ignoredHeaders", ignoredHeaders);
        }
        return ret;
    }
}
