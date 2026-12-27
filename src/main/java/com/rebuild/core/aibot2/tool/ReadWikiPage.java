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
import com.rebuild.core.aibot2.knowledge.WikiCompiler;
import com.rebuild.core.aibot2.knowledge.WikiPageResult;
import com.rebuild.core.aibot2.knowledge.WikiRetriever;
import com.rebuild.utils.JSONUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.Set;

/**
 * @author devezhao
 * @since 2026/12/5
 */
public class ReadWikiPage implements Tool {

    @Override
    public boolean isAnonymous() {
        return true;
    }

    @Override
    public Object tool(String arguments) throws Exception {
        final JSONObject args = JSON.parseObject(arguments);

        String pageId = StringUtils.trimToNull(args.getString("pageId"));
        String title = StringUtils.trimToNull(args.getString("title"));
        String knowledgeId = StringUtils.trimToNull(args.getString("knowledgeId"));
        if (pageId == null && title == null) {
            throw new KnownToolException("pageId 或 title 至少提供一个");
        }

        AibotAgent agent = AibotContextHolder.getAgent();
        // 与 tools/skills 一致：null 表示默认不限制（可用全部启用知识库），空集合表示自定义但未选中任何知识库
        Set<ID> scope = agent != null ? agent.getKnowledgeBases() : null;
        if (scope != null && scope.isEmpty()) {
            return JSONUtils.toJSONObject(
                    new String[]{"status", "message"},
                    new Object[]{"ok", "当前智能体未绑定知识库，请如实告知用户暂无知识库可读取"});
        }

        WikiPageResult page = null;
        if (pageId != null && ID.isId(pageId)) {
            page = WikiRetriever.readPage(ID.valueOf(pageId), scope);
        }
        if (page == null && title != null) {
            ID kbId = ID.isId(knowledgeId) ? ID.valueOf(knowledgeId) : null;
            page = WikiRetriever.readPageByTitle(title, kbId, scope);
        }

        if (page == null) {
            return JSONUtils.toJSONObject(
                    new String[]{"status", "message"},
                    new Object[]{"ok", "未找到该 Wiki 页面，请先用 SearchKnowledge 搜索并确认页面标题"});
        }

        JSONArray links = WikiPageResult.parseLinks(page.getLinks());

        String content = page.getContent();
        if (content != null && content.length() > WikiCompiler.MAX_PAGE_CONTENT) {
            content = content.substring(0, WikiCompiler.MAX_PAGE_CONTENT) + "...";
        }

        JSONObject data = JSONUtils.toJSONObject(
                new String[]{"status", "pageId", "knowledgeId", "knowledgeName", "title", "summary", "content", "links"},
                new Object[]{"ok",
                        page.getPageId() == null ? null : page.getPageId().toLiteral(),
                        page.getKnowledgeId() == null ? null : page.getKnowledgeId().toLiteral(),
                        page.getKnowledgeName(), page.getTitle(), page.getSummary(),
                        content, links});
        if (StringUtils.isNotBlank(page.getSourceLink())) {
            data.put("url", page.getSourceLink());
        }
        if (StringUtils.isNotBlank(page.getSourceFile())) {
            data.put("sourceFile", page.getSourceFile());
        }
        JSONArray sourcePages = WikiPageResult.parsePages(page.getSourcePages());
        if (!sourcePages.isEmpty()) {
            data.put("sourcePages", sourcePages);
        }
        return data;
    }
}
