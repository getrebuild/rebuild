/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.knowledge;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KnowledgeBuilderImagesTest {

    @TempDir
    Path tempDir;

    @Test
    void returnsOnlyRelatedImagesUpToLimit() throws Exception {
        File imagesDir = tempDir.toFile();
        writeImage(imagesDir, "1_patient.png");
        writeImage(imagesDir, "2_fee.png");
        writeImage(imagesDir, "3_patient2.png");

        JSONArray entries = new JSONArray();
        entries.add(entry("1_patient.png", "患者主索引 YYDAH 字段"));
        entries.add(entry("2_fee.png", "住院费用结算流程"));
        entries.add(entry("3_patient2.png", "患者主索引 其他说明"));
        Files.write(new File(imagesDir, "images.json").toPath(),
                entries.toJSONString().getBytes(StandardCharsets.UTF_8));

        String pageText = "患者主索引包含 YYDAH 字段说明";
        List<File> limited = KnowledgeBuilder.findImages(imagesDir, pageText, 1);
        assertEquals(1, limited.size());
        assertEquals("1_patient.png", limited.get(0).getName());

        List<File> all = KnowledgeBuilder.findImages(imagesDir, pageText, 3);
        assertEquals(2, all.size());
        assertTrue(all.stream().noneMatch(file -> "2_fee.png".equals(file.getName())));
    }

    @Test
    void returnsEmptyWhenNoRelatedOrManifestMissing() throws Exception {
        File imagesDir = tempDir.toFile();
        writeImage(imagesDir, "1_fee.png");

        assertTrue(KnowledgeBuilder.findImages(imagesDir, "住院费用结算流程", 3).isEmpty());

        JSONArray entries = new JSONArray();
        entries.add(entry("1_fee.png", "住院费用结算流程"));
        Files.write(new File(imagesDir, "images.json").toPath(),
                entries.toJSONString().getBytes(StandardCharsets.UTF_8));

        assertEquals(1, KnowledgeBuilder.findImages(imagesDir, "住院费用结算流程", 3).size());
        assertTrue(KnowledgeBuilder.findImages(imagesDir, "患者主索引 YYDAH 字段", 3).isEmpty());
    }

    private static JSONObject entry(String file, String description) {
        JSONObject entry = new JSONObject();
        entry.put("file", file);
        entry.put("description", description);
        return entry;
    }

    private static void writeImage(File imagesDir, String name) throws Exception {
        Files.write(new File(imagesDir, name).toPath(), new byte[]{1});
    }
}
