/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.web;

import cn.devezhao.commons.ObjectUtils;
import cn.devezhao.commons.web.ServletUtils;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.rebuild.api.Controller;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.utils.AppUtils;
import com.rebuild.utils.JSONUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.codec.binary.Base64;
import org.apache.commons.lang.BooleanUtils;
import org.apache.commons.lang.StringUtils;
import org.springframework.web.servlet.ModelAndView;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Base Controller.
 * 请求方法可返回 {@link com.rebuild.api.RespBody} 或 {@link JSON}
 *
 * @author Zixin (RB)
 * @since 05/21/2019
 *
 * @see com.rebuild.api.RespBody
 * @see ControllerRespBodyAdvice
 */
@Slf4j
public abstract class BaseController extends Controller {

    /**
     * @param request
     * @return
     * @see AppUtils#getRequestUser(HttpServletRequest)
     */
    protected ID getRequestUser(HttpServletRequest request) {
        ID user = AppUtils.getRequestUser(request);
        if (user == null) {
            throw new InvalidParameterException(Language.L("无效请求用户"));
        }
        return user;
    }

    /**
     * @param request
     * @param reqJson
     * @return
     */
    protected Object getRequestBody(HttpServletRequest request, boolean reqJson) {
        String d = ServletUtils.getRequestString(request);
        if (StringUtils.isBlank(d)) return null;

        int b64 = getIntParameter(request, "b64", 0);
        if (b64 > 0) {
            byte[] bs = Base64.decodeBase64(d.getBytes(StandardCharsets.UTF_8));
            d = new String(bs, StandardCharsets.UTF_8);

            // 2次编码
            if (b64 > 1) {
                bs = Base64.decodeBase64(d.getBytes(StandardCharsets.UTF_8));
                d = new String(bs, StandardCharsets.UTF_8);

                // 最多支持3次编码
                if (b64 > 2) {
                    bs = Base64.decodeBase64(d.getBytes(StandardCharsets.UTF_8));
                    d = new String(bs, StandardCharsets.UTF_8);
                }
            }
        }
        if (!reqJson) return d;

        if (JSONUtils.wellFormat(d)) {
            return JSONUtils.parseSafe(d);
        }
        log.warn("Bad JSON format : {}", d);
        return null;
    }

    /**
     * @param response
     * @param data
     */
    protected void writeSuccess(HttpServletResponse response, Object data) {
        writeJSON(response, formatSuccess(data));
    }

    /**
     * @param response
     * @param message
     */
    protected void writeFailure(HttpServletResponse response, String message) {
        writeJSON(response, formatFailure(message));
    }

    /**
     * @see com.rebuild.api.RespBody
     * @see ControllerRespBodyAdvice
     */
    private void writeJSON(HttpServletResponse response, Object aJson) {
        String aJsonString;
        if (aJson instanceof String) {
            aJsonString = (String) aJson;
        } else {
            aJsonString = JSON.toJSONString(aJson);
        }
        ServletUtils.writeJson(response, aJsonString);
    }

    /**
     * @param request
     * @param name
     * @return
     */
    protected String getParameter(HttpServletRequest request, String name) {
        return request.getParameter(name);
    }

    /**
     * @param request
     * @param name
     * @param defaultValue
     * @return
     */
    protected String getParameter(HttpServletRequest request, String name, String defaultValue) {
        return StringUtils.defaultIfBlank(getParameter(request, name), defaultValue);
    }

    /**
     * @param request
     * @param name
     * @return
     */
    protected String getParameterNotNull(HttpServletRequest request, String name) {
        String v = request.getParameter(name);
        if (StringUtils.isEmpty(v)) {
            throw new InvalidParameterException(Language.L("无效请求参数 (%s=%s)", name, v));
        }
        return v;
    }

    /**
     * @param request
     * @param name
     * @return
     */
    protected int getIntParameter(HttpServletRequest request, String name) {
        return getIntParameter(request, name, 0);
    }

    /**
     * @param request
     * @param name
     * @param defaultValue
     * @return
     */
    protected int getIntParameter(HttpServletRequest request, String name, int defaultValue) {
        String v = request.getParameter(name);
        if (StringUtils.isBlank(v)) return defaultValue;

        try {
            return (int) ObjectUtils.toDouble(v, defaultValue);
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }

    /**
     * @param request
     * @param name
     * @return
     * @see BooleanUtils#toBoolean(String)
     */
    protected boolean getBoolParameter(HttpServletRequest request, String name) {
        String v = request.getParameter(name);
        return v != null && BooleanUtils.toBoolean(v);
    }

    /**
     * @param request
     * @param name
     * @param defaultValue
     * @return
     */
    protected boolean getBoolParameter(HttpServletRequest request, String name, boolean defaultValue) {
        String v = request.getParameter(name);
        return v == null ? defaultValue : BooleanUtils.toBoolean(v);
    }

    /**
     * @param request
     * @param name
     * @return
     */
    protected ID getIdParameter(HttpServletRequest request, String name) {
        String v = request.getParameter(name);
        return ID.isId(v) ? ID.valueOf(v) : null;
    }

    /**
     * @param request
     * @param name
     * @return
     */
    protected ID getIdParameterNotNull(HttpServletRequest request, String name) {
        String v = request.getParameter(name);
        if (v != null) v = v.trim();
        if (ID.isId(v) && v.matches("[0-9a-zA-Z_-]+")) return ID.valueOf(v);
        throw new InvalidParameterException(Language.L("无效请求参数 (%s=%s)", name, v));
    }

    /**
     * @param request
     * @param name
     * @return
     */
    protected ID[] getIdArrayParameter(HttpServletRequest request, String name) {
        String v = request.getParameter(name);
        if (v == null) return ID.EMPTY_ID_ARRAY;

        List<ID> idsList = new ArrayList<>();
        for (String id : v.split("[,;|]")) {
            id = id.trim();
            if (ID.isId(id) && id.matches("[0-9a-zA-Z_-]+")) idsList.add(ID.valueOf(id));
            else log.warn("Bad id string : {}", id);
        }
        return idsList.toArray(new ID[0]);
    }

    /**
     * @param request
     * @param name
     * @return
     */
    protected ID[] getIdArrayParameterNotNull(HttpServletRequest request, String name) {
        ID[] ids = getIdArrayParameter(request, name);
        if (ids == null || ids.length == 0) {
            throw new InvalidParameterException(Language.L("无效请求参数 (%s=%s)", name, request.getParameter(name)));
        }
        return ids;
    }

    /**
     * @param view
     * @return
     */
    protected ModelAndView createModelAndView(String view) {
        view = view.replaceAll("[^a-zA-Z0-9_/\\-]", "");
        return new ModelAndView(view);
    }

    /**
     * @param view
     * @param modelMap
     * @return
     */
    protected ModelAndView createModelAndView(String view, Map<String, Object> modelMap) {
        ModelAndView mv = createModelAndView(view);
        if (modelMap != null && !modelMap.isEmpty()) {
            mv.getModelMap().putAll(modelMap);
        }
        return mv;
    }
}
