/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.service.query;

import cn.devezhao.persist4j.Entity;
import cn.devezhao.persist4j.Field;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.metadata.MetadataHelper;
import com.rebuild.core.metadata.easymeta.DisplayType;
import com.rebuild.core.metadata.easymeta.EasyMetaFactory;
import com.rebuild.core.support.i18n.Language;
import org.apache.commons.lang.StringUtils;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * @author devezhao
 * @since 2027/1/1
 */
public class AdvFilterText {

    private static final Map<String, String> OP_LABELS = new HashMap<>();
    private static final Set<String> OP_NO_VALUE = new HashSet<>(Arrays.asList(
            ParseHelper.NL, ParseHelper.NT, ParseHelper.SFU, ParseHelper.SFB, ParseHelper.SFD,
            ParseHelper.YTA, ParseHelper.TDA, ParseHelper.TTA,
            ParseHelper.PUW, ParseHelper.CUW, ParseHelper.NUW,
            ParseHelper.PUM, ParseHelper.CUM, ParseHelper.NUM,
            ParseHelper.PUQ, ParseHelper.CUQ, ParseHelper.NUQ,
            ParseHelper.PUY, ParseHelper.CUY, ParseHelper.NUY));

    static {
        OP_LABELS.put(ParseHelper.LK, "包含");
        OP_LABELS.put(ParseHelper.NLK, "不包含");
        OP_LABELS.put(ParseHelper.IN, "包含");
        OP_LABELS.put(ParseHelper.NIN, "不包含");
        OP_LABELS.put(ParseHelper.EQ, "等于");
        OP_LABELS.put(ParseHelper.NEQ, "不等于");
        OP_LABELS.put(ParseHelper.GT, "大于");
        OP_LABELS.put(ParseHelper.LT, "小于");
        OP_LABELS.put(ParseHelper.GE, "大于等于");
        OP_LABELS.put(ParseHelper.LE, "小于等于");
        OP_LABELS.put(ParseHelper.BW, "区间");
        OP_LABELS.put(ParseHelper.NL, "为空");
        OP_LABELS.put(ParseHelper.NT, "不为空");
        OP_LABELS.put(ParseHelper.BFD, "..天前");
        OP_LABELS.put(ParseHelper.BFM, "..月前");
        OP_LABELS.put(ParseHelper.BFY, "..年前");
        OP_LABELS.put(ParseHelper.AFD, "..天后");
        OP_LABELS.put(ParseHelper.AFM, "..月后");
        OP_LABELS.put(ParseHelper.AFY, "..年后");
        OP_LABELS.put(ParseHelper.RED, "最近..天");
        OP_LABELS.put(ParseHelper.REM, "最近..月");
        OP_LABELS.put(ParseHelper.REY, "最近..年");
        OP_LABELS.put(ParseHelper.FUD, "未来..天");
        OP_LABELS.put(ParseHelper.FUM, "未来..月");
        OP_LABELS.put(ParseHelper.FUY, "未来..年");
        OP_LABELS.put(ParseHelper.SFU, "本人");
        OP_LABELS.put(ParseHelper.SFB, "本部门");
        OP_LABELS.put(ParseHelper.SFD, "本部门及子部门");
        OP_LABELS.put(ParseHelper.SFT, "所在团队");
        OP_LABELS.put(ParseHelper.YTA, "昨天");
        OP_LABELS.put(ParseHelper.TDA, "今天");
        OP_LABELS.put(ParseHelper.TTA, "明天");
        OP_LABELS.put(ParseHelper.CUW, "本周");
        OP_LABELS.put(ParseHelper.CUM, "本月");
        OP_LABELS.put(ParseHelper.CUQ, "本季度");
        OP_LABELS.put(ParseHelper.CUY, "本年");
        OP_LABELS.put(ParseHelper.PUW, "上周");
        OP_LABELS.put(ParseHelper.NUW, "下周");
        OP_LABELS.put(ParseHelper.PUM, "上月");
        OP_LABELS.put(ParseHelper.NUM, "下月");
        OP_LABELS.put(ParseHelper.PUQ, "上季度");
        OP_LABELS.put(ParseHelper.NUQ, "下季度");
        OP_LABELS.put(ParseHelper.PUY, "去年");
        OP_LABELS.put(ParseHelper.NUY, "明年");
        OP_LABELS.put(ParseHelper.EVW, "本周..");
        OP_LABELS.put(ParseHelper.EVM, "本月..");
        OP_LABELS.put(ParseHelper.EVY, "本年..");
        OP_LABELS.put(ParseHelper.EVW2, "每周..");
        OP_LABELS.put(ParseHelper.EVM2, "每月..");
        OP_LABELS.put(ParseHelper.EVY2, "每年..");
        OP_LABELS.put(ParseHelper.YYY, "指定..年");
        OP_LABELS.put(ParseHelper.MMM, "指定..月");
        OP_LABELS.put(ParseHelper.DDD, "指定..天");
        OP_LABELS.put(ParseHelper.HHH, "指定..时");
        OP_LABELS.put(ParseHelper.REP, "重复");
    }

    /**
     * @param filterExpr
     * @return
     */
    public static JSONArray toTexts(JSONObject filterExpr) {
        if (!ParseHelper.validAdvFilter(filterExpr)) return new JSONArray();

        return toTexts(
                MetadataHelper.getEntity(filterExpr.getString("entity")),
                filterExpr.getJSONArray("items"));
    }

    /**
     * @param entity
     * @param items
     * @return
     */
    public static JSONArray toTexts(Entity entity, JSONArray items) {
        if (items == null || items.isEmpty()) return new JSONArray();

        JSONArray texts = new JSONArray();
        for (int i = 0; i < items.size(); i++) {
            Object item = items.get(i);
            texts.add(item instanceof JSONObject ? toText(entity, (JSONObject) item) : "");
        }
        return texts;
    }

    /**
     * @param entity
     * @param item
     * @return
     */
    public static String toText(Entity entity, JSONObject item) {
        if (item == null) return "";

        String fieldName = stripNameFlag(item.getString("field"));
        Field field = StringUtils.isBlank(fieldName) ? null : MetadataHelper.getLastJoinField(entity, fieldName);
        String label = field != null ? Language.L(field) : fieldName;

        String op = StringUtils.trimToEmpty(item.getString("op"));
        String opLabel = opLabel(op);
        String value = conditionValue(item, field, op);

        StringBuilder text = new StringBuilder(label);
        if (StringUtils.isNotBlank(opLabel)) text.append(' ').append(opLabel);
        if (StringUtils.isNotBlank(value)) text.append(' ').append(value);
        return text.toString().trim();
    }

    private static String stripNameFlag(String fieldName) {
        String name = StringUtils.trimToEmpty(fieldName);
        if (name.startsWith("&amp;")) {
            name = name.substring(5);
        } else if (name.startsWith("&")) {
            name = name.substring(1);
        }
        return name;
    }

    private static String opLabel(String op) {
        if (StringUtils.isBlank(op)) return "";
        String key = OP_LABELS.get(op.toUpperCase());
        return key == null ? op : Language.L(key);
    }

    private static String conditionValue(JSONObject item, Field field, String op) {
        if (StringUtils.isBlank(op) || OP_NO_VALUE.contains(op.toUpperCase())) return "";

        String value = valueToString(item.get("value"));
        if (StringUtils.isBlank(value)) return "";

        if (field != null && EasyMetaFactory.getDisplayType(field) == DisplayType.BOOL) {
            if ("T".equalsIgnoreCase(value) || "true".equalsIgnoreCase(value) || "1".equals(value)) {
                return Language.L("是");
            } else if ("F".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value) || "0".equals(value)) {
                return Language.L("否");
            }
        }

        String value2 = valueToString(item.get("value2"));
        if (StringUtils.isNotBlank(value2)) {
            return value + " ~ " + value2;
        }
        return value;
    }

    private static String valueToString(Object value) {
        if (value == null) return "";
        if (value instanceof JSONArray) {
            StringBuilder sb = new StringBuilder();
            for (Object o : (JSONArray) value) {
                if (sb.length() > 0) sb.append(',');
                if (o != null) sb.append(o);
            }
            return sb.toString();
        }
        return value.toString();
    }
}
