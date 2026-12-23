/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.knowledge;

import com.alibaba.fastjson.JSONArray;
import com.rebuild.core.aibot2.vector.VectorData;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WikiCompilerTest {

    @Test
    void tracksOriginalPdfPagesInSections() {
        String content = "文件（患者表.pdf）内容如下：\n\n"
                + String.format(VectorData.SOURCE_PAGE_MARKER, 1)
                + "\n\n患者主索引字段：医院内部档案号\n\n"
                + String.format(VectorData.SOURCE_PAGE_MARKER, 2)
                + "\n\n住院费用字段：总费用\n\n"
                + "文件（患者表.pdf）内容结束";

        List<ChunkStrategy.Chunk> chunks = WikiCompiler.segment(KnowledgeBuilder.SOURCE_FILE, content);
        assertTrue(chunks.size() >= 2);
        assertEquals(1, chunks.get(0).getSourcePage());
        assertEquals(2, chunks.get(chunks.size() - 1).getSourcePage());
        assertFalse(chunks.get(0).getContent().contains("__RB_PAGE"));
    }

    @Test
    void parsesSourcePages() {
        JSONArray pages = WikiPageResult.parsePages("[1,3]");
        assertEquals(2, pages.size());
        assertEquals(3, pages.getIntValue(1));
        assertTrue(WikiPageResult.parsePages(null).isEmpty());
    }
}
