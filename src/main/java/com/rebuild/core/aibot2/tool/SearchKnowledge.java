/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.tool;

import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.aibot2.AibotAgent;
import com.rebuild.core.aibot2.AibotContextHolder;
import com.rebuild.core.aibot2.knowledge.KnowledgeBuilder;
import com.rebuild.core.aibot2.knowledge.WikiPageResult;
import com.rebuild.core.aibot2.knowledge.WikiRetriever;
import com.rebuild.core.aibot2.service.AibotConfigManager;
import com.rebuild.core.configuration.ConfigBean;
import com.rebuild.utils.JSONUtils;
import org.apache.commons.lang3.StringUtils;

import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.rebuild.core.aibot2.knowledge.KnowledgeBuilder.IMAGES_ROOT;

/**
 * @author devezhao
 * @since 2026/8/5
 */
public class SearchKnowledge implements Tool {

    @Override
    public boolean isAnonymous() {
        return true;
    }

    private static final int DEFAULT_TOP_K = 4;
    private static final int MAX_TOP_K = 20;
    private static final int MAX_IMAGES = 3;

    @Override
    public Object tool(String arguments) throws Exception {
        final JSONObject args = JSON.parseObject(arguments);

        String query = args.getString("query");
        if (StringUtils.isBlank(query)) {
            throw new KnownToolException("搜索查询语句不能为空");
        }

        AibotAgent agent = AibotContextHolder.getAgent();
        // 与 tools/skills 一致：null 表示默认不限制（可用全部启用知识库），空集合表示自定义但未选中任何知识库
        Set<ID> scope = agent != null ? agent.getKnowledgeBases() : null;

        if (scope != null && scope.isEmpty()) {
            return JSONUtils.toJSONObject(
                    new String[]{"status", "message"},
                    new Object[]{"ok", "当前智能体未绑定知识库，请如实告知用户暂无知识库可搜索，不要编造内容"});
        }

        // 未配置可用知识库时直接告知，与「有知识库但未匹配」区分开
        if (!hasEnabledKnowledge(scope)) {
            return JSONUtils.toJSONObject(
                    new String[]{"status", "message"},
                    new Object[]{"ok", "系统未配置知识库（或知识库均已禁用），请如实告知用户当前无知识库可搜索，不要编造内容"});
        }

        int topK = args.getIntValue("topK");
        if (topK < 1) topK = DEFAULT_TOP_K;
        if (topK > MAX_TOP_K) topK = MAX_TOP_K;

        List<WikiPageResult> pages = WikiRetriever.retrieve(query, topK, scope);

        // 空结果附带引导，避免模型编造答案或盲目重试
        if (pages.isEmpty()) {
            return JSONUtils.toJSONObject(
                    new String[]{"status", "message", "total"},
                    new Object[]{"ok", "未在知识库中检索到与查询相关的页面，请如实告知用户未找到，不要编造答案。可建议用户更换关键词后重试", 0});
        }

        JSONArray results = new JSONArray();
        JSONArray images = new JSONArray();
        Set<String> seenImageKeys = new HashSet<>();
        for (WikiPageResult page : pages) {
            if (images.size() < MAX_IMAGES) {
                for (File image : KnowledgeBuilder.findImages(page, MAX_IMAGES)) {
                    addImage(images, seenImageKeys, page, image);
                    if (images.size() >= MAX_IMAGES) break;
                }
            }

            JSONObject item = new JSONObject();
            item.put("knowledgeName", page.getKnowledgeName());
            item.put("knowledgeId", page.getKnowledgeId() == null ? null : page.getKnowledgeId().toLiteral());
            item.put("pageId", page.getPageId() == null ? null : page.getPageId().toLiteral());
            item.put("title", page.getTitle());
            item.put("summary", page.getSummary());
            item.put("content", page.getContent());
            item.put("score", page.getScore());
            item.put("links", WikiPageResult.parseLinks(page.getLinks()));

            if (StringUtils.isNotBlank(page.getSourceLink())) {
                item.put("url", page.getSourceLink());
            }
            if (StringUtils.isNotBlank(page.getSourceFile())) {
                item.put("sourceFile", page.getSourceFile());
            }
            JSONArray sourcePages = WikiPageResult.parsePages(page.getSourcePages());
            if (!sourcePages.isEmpty()) {
                item.put("sourcePages", sourcePages);
            }
            results.add(item);
        }

        JSONObject data = JSONUtils.toJSONObject(
                new String[]{"status", "results", "total"},
                new Object[]{"ok", results, results.size()});
        if (!images.isEmpty()) data.put("images", images);
        return data;
    }

    private static void addImage(JSONArray images, Set<String> seenImageKeys,
                                 WikiPageResult page, File image) {
        if (images.size() >= MAX_IMAGES) return;

        String knowledgeId = page.getKnowledgeId().toLiteral();
        String key = IMAGES_ROOT + knowledgeId + "/" + image.getName() + "?local=yes";
        if (!seenImageKeys.add(key)) return;

        JSONObject imageJson = new JSONObject();
        imageJson.put("key", key);
        imageJson.put("name", image.getName());
        images.add(imageJson);
    }

    /**
     * 是否存在已启用（未禁用）的知识库
     *
     * @param scope
     * @return
     */
    private boolean hasEnabledKnowledge(Set<ID> scope) {
        for (ConfigBean kb : AibotConfigManager.instance.getKnowledgeConfigs()) {
            if (Boolean.TRUE.equals(kb.getBoolean("isDisabled"))) continue;
            if (scope == null || scope.contains(kb.getID("id"))) return true;
        }
        return false;
    }
}
