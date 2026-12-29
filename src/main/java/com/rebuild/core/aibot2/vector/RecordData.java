/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.vector;

import cn.devezhao.persist4j.Entity;
import cn.devezhao.persist4j.Field;
import cn.devezhao.persist4j.Record;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.Application;
import com.rebuild.core.aibot2.Prompts;
import com.rebuild.core.metadata.EntityHelper;
import com.rebuild.core.metadata.MetadataHelper;
import com.rebuild.core.metadata.easymeta.DisplayType;
import com.rebuild.core.metadata.easymeta.EasyMetaFactory;
import com.rebuild.core.service.query.QueryHelper;
import com.rebuild.core.support.general.FieldValueHelper;
import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.List;

import static org.apache.commons.lang3.StringUtils.EMPTY;

/**
 * 记录
 *
 * @author Zixin
 * @since 2025/4/18
 */
public class RecordData implements VectorData {

    private final ID recordId;
    private final boolean hasDetails;
    private final String[] relateds;

    public RecordData(ID recordId) {
        this(recordId, true, null);
    }

    public RecordData(ID recordId, boolean hasDetails, String[] relateds) {
        this.recordId = recordId;
        this.hasDetails = hasDetails;
        this.relateds = relateds;
    }

    @Override
    public String toVector() {
        final Record r = Application.getQueryFactory().recordNoFilter(recordId);

        StringBuilder v = new StringBuilder();
        v.append("## ").append(EasyMetaFactory.getLabel(r.getEntity()))
                .append("（recordId=").append(recordId.toLiteral()).append("）").append(NN);
        for (String fieldName : r.getAvailableFields()) {
            Field field = r.getEntity().getField(fieldName);
            if (isFilterField(field)) continue;

            String value = clearedFieldValue(r.getObjectValue(fieldName), field);
            if (StringUtils.isBlank(value)) continue;

            String label = EasyMetaFactory.getLabel(field);
            v.append(label).append(": ").append(VectorData.flatten(value)).append(N);
        }

        if (hasDetails && r.getEntity().getDetailEntity() != null) {
            v.append(N).append("## 明细记录").append(NN);

            for (Entity de : r.getEntity().getDetialEntities()) {
                v.append("### ").append(EasyMetaFactory.getLabel(de)).append(NN);
                List<ID> dids = QueryHelper.detailIdsNoFilter(recordId, de);

                if (!dids.isEmpty()) {
                    String didsTable = new ListData(null).toVector(dids.toArray(new ID[0]), de);
                    v.append(didsTable).append(N);
                }
            }
        }

        if (ArrayUtils.isNotEmpty(relateds)) {
            v.append(N).append("## 相关记录").append(NN);

            for (String related : relateds) {
                Entity re = MetadataHelper.getEntity(related);
                ID[] ids = QueryHelper.queryRelatedIds(r.getPrimary(), re);

                // TODO 无明细
                if (ArrayUtils.isNotEmpty(ids)) {
                    v.append("### ").append(EasyMetaFactory.getLabel(re)).append(NN);
                    String relatedTable = new ListData(null).toVector(ids, re);
                    v.append(relatedTable).append(N);
                }
            }
        }

        v.append(N).append(Prompts.render("record-data-guidance",
                "detail", hasDetails ? "包含当前记录及明细记录，" : "包含当前记录，"));

        return v.toString();
    }

    /**
     * @param value
     * @param field
     * @return
     */
    protected static String clearedFieldValue(Object value, Field field) {
        DisplayType dt = EasyMetaFactory.getDisplayType(field);
        if (dt == DisplayType.SIGN || dt == DisplayType.BARCODE
                || dt == DisplayType.AVATAR) return EMPTY;

        if (dt == DisplayType.REFERENCE || dt == DisplayType.ANYREFERENCE
                || dt == DisplayType.N2NREFERENCE) {
            return formatReferenceValue(FieldValueHelper.wrapFieldValue(value, field, false));
        }

        Object o = FieldValueHelper.wrapFieldValue(value, field, true);
        return o == null ? EMPTY : o.toString();
    }

    private static String formatReferenceValue(Object value) {
        if (value == null) return EMPTY;
        if (value instanceof JSONObject) {
            return formatReferenceItem((JSONObject) value);
        }
        if (value instanceof JSONArray) {
            List<String> items = new ArrayList<>();
            for (Object item : (JSONArray) value) {
                if (item instanceof JSONObject) {
                    items.add(formatReferenceItem((JSONObject) item));
                } else if (item != null) {
                    items.add(item.toString());
                }
            }
            return StringUtils.join(items, ", ");
        }
        return value.toString();
    }

    private static String formatReferenceItem(JSONObject item) {
        String text = StringUtils.defaultString(item.getString("text"));
        String id = item.getString("id");
        return StringUtils.isBlank(id) ? text : text + "（recordId=" + id + "）";
    }

    /**
     * 是否过滤字段
     *
     * @param field
     * @return
     */
    protected static boolean isFilterField(Field field) {
        if (MetadataHelper.isSystemField(field)) return true;

        String fieldName = field.getName();
        if (EntityHelper.ApprovalState.equals(fieldName)
                || EntityHelper.CreatedOn.equals(fieldName)) {
            return false;
        }

        return MetadataHelper.isCommonsField(field);
    }
}
