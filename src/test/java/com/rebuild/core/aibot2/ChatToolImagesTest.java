/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2;

import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import org.junit.jupiter.api.Test;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatToolImagesTest {

    @Test
    void collectsUniqueToolImagesWithLimit() {
        String result = "{\"status\":\"ok\",\"images\":["
                + "{\"key\":\"1.png\"},"
                + "{\"key\":\"1.png\"},"
                + "{\"key\":\"2.png\"},"
                + "{\"key\":\"3.png\"},"
                + "{\"key\":\"4.png\"}]}";

        JSONArray images = ChatStreamExecutor.collectToolImages(null, Collections.singletonList(result));
        assertEquals(3, images.size());
        assertEquals("1.png", images.getJSONObject(0).getString("key"));
        assertEquals("3.png", images.getJSONObject(2).getString("key"));
    }

    @Test
    void collectsKnowledgeSourcesFromTools() {
        String search = "{\"status\":\"ok\",\"results\":["
                + "{\"knowledgeName\":\"接口文档\",\"title\":\"患者基本信息接口\",\"pageId\":\"1\"},"
                + "{\"knowledgeName\":\"接口文档\",\"title\":\"患者基本信息接口\",\"pageId\":\"1\"},"
                + "{\"knowledgeName\":\"接口文档\",\"title\":\"住院患者基本信息\",\"pageId\":\"2\"}]}";
        String readPage = "{\"status\":\"ok\",\"knowledgeName\":\"操作手册\",\"title\":\"新增客户\"}";

        JSONArray sources = ChatStreamExecutor.collectToolSources(null,
                java.util.Arrays.asList(search, readPage));
        assertEquals(3, sources.size());
        assertEquals("患者基本信息接口", sources.getJSONObject(0).getString("title"));
        assertEquals("操作手册", sources.getJSONObject(2).getString("knowledgeName"));
    }

    @Test
    void mergesSourcePagesByDocument() {
        String search = "{\"status\":\"ok\",\"results\":["
                + "{\"knowledgeName\":\"接口文档\",\"title\":\"患者主索引\",\"sourceFile\":\"患者表.pdf\",\"sourcePages\":[2,3]},"
                + "{\"knowledgeName\":\"接口文档\",\"title\":\"住院费用\",\"sourceFile\":\"患者表.pdf\",\"sourcePages\":[5]},"
                + "{\"knowledgeName\":\"接口文档\",\"title\":\"患者主索引\",\"sourceFile\":\"患者表.pdf\",\"sourcePages\":[3]}]}";

        JSONArray sources = ChatStreamExecutor.collectToolSources(null, Collections.singletonList(search));
        assertEquals(1, sources.size());
        JSONObject source = sources.getJSONObject(0);
        assertEquals("患者表.pdf", source.getString("document"));
        JSONArray pages = source.getJSONArray("pages");
        assertEquals(3, pages.size());
        assertEquals(2, pages.getIntValue(0));
        assertEquals(5, pages.getIntValue(2));
    }

    @Test
    void serializesMessageSources() {
        JSONArray sources = new JSONArray();
        JSONObject source = new JSONObject();
        source.put("knowledgeName", "接口文档");
        source.put("title", "患者基本信息接口");
        sources.add(source);

        Message message = new Message(Message.ROLE_AI, "answer", null, null,
                (ID) null, null, null, null, sources);
        JSONObject json = message.toJSON();
        assertEquals(1, json.getJSONArray("sources").size());
    }

    @Test
    void serializesMessageImages() {
        JSONArray images = new JSONArray();
        JSONObject image = new JSONObject();
        image.put("key", "1.png");
        images.add(image);

        Message message = new Message(Message.ROLE_AI, "answer", null, null,
                (ID) null, null, null, images);
        JSONObject json = message.toJSON();
        assertTrue(json.containsKey("images"));
        assertEquals(1, json.getJSONArray("images").size());
    }
}
