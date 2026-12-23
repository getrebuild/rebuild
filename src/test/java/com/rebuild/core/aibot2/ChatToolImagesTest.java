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
