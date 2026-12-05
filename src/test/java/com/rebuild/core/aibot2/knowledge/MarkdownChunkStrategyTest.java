/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.knowledge;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarkdownChunkStrategyTest {

    @Test
    void splitsLongTableByRowsAndRepeatsHeader() {
        StringBuilder md = new StringBuilder("## 报价规则\n\n| 产品 | 价格 |\n| --- | --- |\n");
        for (int i = 0; i < 500; i++) {
            md.append("| 产品").append(i).append(" | ").append(i * 100).append(" |\n");
        }

        List<ChunkStrategy.Chunk> chunks = new MarkdownChunkStrategy().chunk(md.toString(), 6000);

        assertTrue(chunks.size() > 1);
        for (ChunkStrategy.Chunk chunk : chunks) {
            assertTrue(chunk.getContent().startsWith("| 产品 | 价格 |\n| --- | --- |"));
            assertTrue(chunk.getTitle().startsWith("报价规则"));
            assertTrue(chunk.getContent().split("\n").length <= 22);
        }
        assertEquals("报价规则", chunks.get(0).getTitle());
        assertEquals("报价规则（续2）", chunks.get(1).getTitle());
    }
}
