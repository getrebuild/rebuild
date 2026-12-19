/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.utils;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONAware;
import com.alibaba.fastjson.JSONObject;
import com.alibaba.fastjson.JSONPath;
import com.alibaba.fastjson.parser.Feature;
import com.alibaba.fastjson.serializer.SerializerFeature;
import org.apache.commons.lang.StringUtils;
import org.springframework.util.Assert;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * JSON format
 *
 * @author devezhao
 * @since 09/29/2018
 */
public class JSONUtils {

    public static final String EMPTY_OBJECT_STR = "{}";
    public static final String EMPTY_ARRAY_STR = "[]";
    public static final JSONObject EMPTY_OBJECT = new JSONObject(Collections.emptyMap());
    public static final JSONArray EMPTY_ARRAY = new JSONArray(Collections.emptyList());

    /**
     * @param key
     * @param value
     * @return
     */
    public static JSONObject toJSONObject(String key, Object value) {
        return toJSONObject(new String[]{key}, new Object[]{value});
    }

    /**
     * @param keys
     * @param values
     * @return
     */
    public static JSONObject toJSONObject(String[] keys, Object[] values) {
        Assert.isTrue(values.length >= keys.length, "K/V length mismatch");

        Map<String, Object> map = new HashMap<>(keys.length);
        for (int i = 0; i < keys.length; i++) {
            map.put(keys[i], values[i]);
        }
        return (JSONObject) JSON.toJSON(map);
    }

    /**
     * @param keys
     * @param valuesArray
     * @return
     */
    public static JSONArray toJSONObjectArray(String[] keys, Object[][] valuesArray) {
        List<Map<String, Object>> array = new ArrayList<>();
        for (Object[] o : valuesArray) {
            Map<String, Object> map = new HashMap<>(keys.length);
            for (int i = 0; i < keys.length; i++) {
                map.put(keys[i], o[i]);
            }
            array.add(map);
        }
        return (JSONArray) JSON.toJSON(array);
    }

    /**
     * @param items
     * @return
     */
    public static JSONArray toJSONArray(JSONable[] items) {
        if (items == null || items.length == 0) {
            return EMPTY_ARRAY;
        }

        JSONArray array = new JSONArray();
        for (JSONable e : items) {
            array.add(e.toJSON());
        }
        return array;
    }

    /**
     * @param json
     * @return
     */
    public static JSON clone(JSON json) {
        return (JSON) JSON.parse(json.toJSONString());
    }

    /**
     * @param json
     * @return
     */
    public static String prettyPrint(Object json) {
        return JSON.toJSONString(json,
                SerializerFeature.PrettyFormat, SerializerFeature.WriteMapNullValue);
    }

    /**
     * 转为可安全直接输出到页面脚本的 JSON 文本
     * 将 `<` 转义为 `\u003C`，避免内容闭合 `<script>`；JS/JSON 解析后值不变
     *
     * @param data JSON 对象/数组、{@link JSONable} 或已序列化的 JSON 字符串
     * @return 转义后的 JSON 文本；入参为 null 返回 null
     */
    public static String toSafeJson(Object data) {
        if (data == null) return null;

        final String json;
        if (data instanceof String) {
            json = (String) data;
        } else if (data instanceof JSONAware) {
            json = ((JSONAware) data).toJSONString();
        } else {
            json = JSON.toJSONString(data);
        }
        return json.replace("<", "\\u003C");
    }

    /**
     * @param text
     * @return
     */
    public static boolean wellFormat(Object text) {
        if (text == null) return false;
        if (text instanceof JSON) return true;

        String text2 = text.toString().trim();
        if (StringUtils.isBlank(text2)) return false;
        return (text2.startsWith("{") && text2.endsWith("}")) || (text2.startsWith("[") && text2.endsWith("]"));
    }

    /**
     * @param text
     * @return
     */
    public static JSON parseSafe(String text) {
        return (JSON) JSON.parse(text, Feature.SafeMode);
    }

    /**
     * @param data
     * @param path
     * @return
     * @see JSONPath#eval(Object, String)
     */
    public static Object getValue(JSON data, String path) {
        if (data == null || StringUtils.isBlank(path)) return null;
        return JSONPath.eval(data, path);
    }
}
