/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.aibot2.AibotContextHolder;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 按需加载工具定义（元工具，不注册到管理工具清单）
 *
 * @author Zixin
 * @since 2026/12
 */
public class LoadTools implements Tool {

    @Override
    public boolean isAnonymous() {
        return true;
    }

    @Override
    public Object tool(String arguments) throws Exception {
        JSONObject args = ToolHelper.parseObject(arguments);
        JSONArray tools = args == null ? null : args.getJSONArray("tools");
        if (CollectionUtils.isEmpty(tools)) {
            throw new KnownToolException("请提供要加载的工具名称列表 tools");
        }

        Set<String> eligible = ToolDefs.eligibleOnDemandTools(AibotContextHolder.getAgent());
        Set<String> loaded = new LinkedHashSet<>();
        Set<String> unavailable = new LinkedHashSet<>();
        for (Object o : tools) {
            if (o == null) continue;
            String name = String.valueOf(o).trim();
            if (name.isEmpty()) continue;
            if (eligible.contains(name)) loaded.add(name);
            else unavailable.add(name);
        }
        if (loaded.isEmpty()) {
            throw new KnownToolException("没有可加载的工具：" + StringUtils.join(unavailable, "、"));
        }

        JSONObject result = new JSONObject(true);
        result.put("status", "ok");
        result.put("loaded", loaded);
        result.put("message", "已加载工具定义：" + StringUtils.join(loaded, "、")
                + "。现在可直接调用，无需再次调用 LoadTools"
                + (unavailable.isEmpty() ? "" : "；以下工具不存在或当前不可用：" + StringUtils.join(unavailable, "、")));
        return result.toJSONString();
    }
}
