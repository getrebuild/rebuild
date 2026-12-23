/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.service.dashboard.charts;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.utils.JSONUtils;
import org.apache.commons.lang.StringUtils;

import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.List;

/**
 * 散点图
 *
 * @author ZHAO
 * @since 2020/4/25
 */
public class ScatterChart extends ChartData {

    protected ScatterChart(JSONObject config) {
        super(config);
    }

    @Override
    public JSON build() {
        Dimension[] dims = getDimensions();
        Numerical[] nums = getNumericals();

        JSONArray series = new JSONArray();
        List<String> dataFlags = new ArrayList<>();
        List<String> dataColors = new ArrayList<>();

        // 模式1: 0-DMI + N-NUM
        if (dims.length == 0) {
            Object[][] dataRaw = createQuery(buildSql(nums)).array();
            this.calcFormula43(dataRaw, nums);

            for (Object[] item : dataRaw) {
                for (int i = 0; i < item.length; i++) {
                    item[i] = wrapAxisValue(nums[i], item[i]);
                }
            }

            JSONObject item = JSONUtils.toJSONObject(
                    new String[]{"data"},
                    new Object[]{dataRaw});
            series.add(item);
        }
        // 模式2: N-DMI + N-NUM
        else {
            for (Dimension dim : dims) {
                Object[][] dataRaw = createQuery(buildSql(dim, nums, true)).array();
                this.calcFormula43(dataRaw, nums);

                for (Object[] item : dataRaw) {
                    String label = wrapAxisValue(dim, item[0]);
                    for (int i = 1; i < item.length; i++) {
                        item[i - 1] = wrapAxisValue(nums[i - 1], item[i]);
                    }
                    item[item.length - 1] = label;
                }

                JSONObject item = JSONUtils.toJSONObject(
                        new String[]{"data", "name"},
                        new Object[]{dataRaw, dim.getLabel()});
                series.add(item);
            }
        }

        String[] dataLabel = new String[nums.length];
        for (int i = 0; i < nums.length; i++) {
            dataLabel[i] = nums[i].getLabel();
            dataFlags.add(getNumericalFlag(nums[i]));
            dataColors.add(nums[i].getColor());
        }

        JSONObject renderOption = config.getJSONObject("option");
        if (renderOption == null) renderOption = new JSONObject();
        renderOption.put("dataFlags", dataFlags);
        renderOption.put("dataColors", dataColors);

        // 均线按明细数据计算（有维度时点位为分组聚合值）
        if (dims.length > 0 && renderOption.getBooleanValue("showMarkLine")) {
            JSONArray numsAvg = new JSONArray();
            for (Numerical num : nums) {
                // 过滤条件与数据查询保持一致
                numsAvg.add(getDetailAvg(num, nums[0]));
            }
            JSONArray avgValues = new JSONArray();
            for (int i = 0; i < dims.length; i++) {
                avgValues.add(numsAvg);
            }
            renderOption.put("avgValues", avgValues);
        }

        return JSONUtils.toJSONObject(
                new String[]{"series", "dataLabel", "_renderOption"},
                new Object[]{series, dataLabel, renderOption});
    }

    private String buildSql(Numerical[] nums) {
        List<String> numSqlItems = new ArrayList<>();
        for (Numerical num : nums) {
            numSqlItems.add(num.getSqlName());
        }

        String sql = "select {0} from {1} where {2}";
        sql = MessageFormat.format(sql,
                StringUtils.join(numSqlItems, ", "),
                getSourceEntity().getName(), getFilterSql());
        return appendSqlSort(sql);
    }
}
