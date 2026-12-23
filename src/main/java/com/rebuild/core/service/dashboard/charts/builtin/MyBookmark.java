package com.rebuild.core.service.dashboard.charts.builtin;

import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.api.user.PageTokenVerify;
import com.rebuild.core.service.dashboard.charts.ChartData;
import com.rebuild.core.support.RebuildConfiguration;
import com.rebuild.core.support.i18n.Language;
import com.rebuild.utils.JSONUtils;
import org.apache.commons.lang.StringUtils;

/**
 * 我的常用
 *
 * @author devezhao
 * @since 2025/12/3
 */
public class MyBookmark extends ChartData implements BuiltinChart {

    // 虚拟ID
    public static final ID MYID = ID.valueOf("017-9000000000000008");

    public MyBookmark() {
        super(null);
        this.config = getChartConfig();
    }

    @Override
    public ID getChartId() {
        return MYID;
    }

    @Override
    public String getChartTitle() {
        return Language.L("我的常用");
    }

    @Override
    public JSON build() {
        String ckey = "MyBookmark:" + getUser();
        String s = RebuildConfiguration.getCustomValue(ckey);
        if (s == null) return JSONUtils.EMPTY_ARRAY;

        JSONArray array = JSON.parseArray(s);
        for (int i = 0; i < array.size(); i++) {
            JSONObject item = array.getJSONObject(i);
            if (item == null || item.getIntValue("actionType") != 3) continue;

            JSONArray actionParams = item.getJSONArray("actionParams");
            if (actionParams == null || actionParams.isEmpty()) continue;

            String url = actionParams.getString(0);
            if (StringUtils.isNotBlank(url)) {
                actionParams.set(0, PageTokenVerify.replacePageToken(url, getUser()));
            }
        }
        return array;
    }
}
