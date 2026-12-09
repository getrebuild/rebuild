/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.vector;

import com.rebuild.core.aibot2.Config;
import org.apache.poi.common.usermodel.PictureType;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocumentContentParserTest {

    @TempDir
    Path tempDir;

    @Test
    void extractsMarkdownAbsoluteImageAndIgnoresRelativeOrCodeBlock() throws Exception {
        Path markdown = tempDir.resolve("manual.md");
        String content = "# 操作手册\n\n1. 点击新增\n\n"
                + "![界面截图](https://example.com/shot)\n\n"
                + "![本地图](images/local.png)\n\n"
                + "```md\n![示例](https://example.com/code-example.png)\n```\n\n"
                + "2. 保存";
        Files.write(markdown, content.getBytes(StandardCharsets.UTF_8));

        TestableSupport support = new TestableSupport(tempDir);
        support.remoteImage = createPng(20);
        File imagesDir = tempDir.resolve("AIBOT_KBS/kb1").toFile();
        DocumentContentParser.ParsedContent result = new DocumentContentParser(support, imagesDir).parse(
                markdown.toFile(), Config.TIKA.detect(markdown.toFile()));

        assertTrue(result.text.contains("界面截图"));
        assertTrue(result.text.contains("截图文字 ABC"));
        assertEquals(1, result.successCount);
        assertTrue(result.complete);
        assertEquals(1, support.downloadUrls.size());
        assertEquals("https://example.com/shot", support.downloadUrls.get(0));
        assertTrue(new File(imagesDir, "1_界面截图.png").isFile());
        assertTempFilesCleaned(support);
    }

    @Test
    void persistsImageWithoutVisionModel() throws Exception {
        Path markdown = tempDir.resolve("no-vision.md");
        Files.write(markdown, ("# 操作手册\n\n![界面截图](https://example.com/shot)")
                .getBytes(StandardCharsets.UTF_8));

        TestableSupport support = new TestableSupport(tempDir);
        support.vision = false;
        support.remoteImage = createPng(30);
        File imagesDir = tempDir.resolve("AIBOT_KBS/kb2").toFile();
        DocumentContentParser.ParsedContent result = new DocumentContentParser(support, imagesDir).parse(
                markdown.toFile(), Config.TIKA.detect(markdown.toFile()));

        assertTrue(result.text.contains("操作手册"));
        assertFalse(result.text.contains("截图文字 ABC"));
        assertEquals(0, result.successCount);
        assertTrue(result.complete);
        assertTrue(support.calls.isEmpty());
        assertTrue(new File(imagesDir, "1_界面截图.png").isFile());
        assertTempFilesCleaned(support);
    }

    @Test
    void sanitizesImageFilenames() {
        assertEquals("界面截图", AibotFileSupport.safeImageName("../目录/界面截图.PNG"));
        assertEquals("a_b_c_截图", AibotFileSupport.safeImageName("a:b*c?截图.jpg"));
        assertEquals("", AibotFileSupport.safeImageName("///"));
    }

    @Test
    void extractsDocxEmbeddedImage() throws Exception {
        Path docx = tempDir.resolve("with-image.docx");
        createDocx(docx, "合同正文");

        TestableSupport support = new TestableSupport(tempDir);
        DocumentContentParser.ParsedContent result = parser(support).parse(
                docx.toFile(), Config.TIKA.detect(docx.toFile()));

        assertTrue(result.text.contains("合同正文"));
        assertTrue(result.text.contains("截图文字 ABC"));
        assertEquals(1, result.successCount);
        assertTrue(result.complete);
        assertEquals(1, support.calls.size());
        assertEquals(1, support.calls.get(0).size());
        assertFalse(support.calls.get(0).get(0).exists());
        assertTempFilesCleaned(support);
    }

    private static DocumentContentParser parser(TestableSupport support) {
        return new DocumentContentParser(support);
    }

    private static void assertTempFilesCleaned(TestableSupport support) {
        assertTrue(support.tempFiles.stream().noneMatch(File::exists));
    }

    private void createDocx(Path path, String bodyText) throws Exception {
        try (XWPFDocument document = new XWPFDocument()) {
            XWPFParagraph paragraph = document.createParagraph();
            paragraph.createRun().setText(bodyText);
            paragraph.createRun().addPicture(new ByteArrayInputStream(createPng(40)),
                    PictureType.PNG, "screenshot.png", 320, 180);
            document.write(Files.newOutputStream(path));
        }
    }

    private static byte[] createPng(int red) throws Exception {
        int width = 320;
        int height = 180;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(new Color(Math.min(255, red), 80, 120));
            graphics.fillRect(0, 0, width, height);
            graphics.setColor(Color.WHITE);
            graphics.drawString("SCREENSHOT", 20, 40);
        } finally {
            graphics.dispose();
        }
        Path file = Files.createTempFile("file-data-test-", ".png");
        try {
            ImageIO.write(image, "png", file.toFile());
            return Files.readAllBytes(file);
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static class TestableSupport extends AibotFileSupport {
        private final Path tempDir;
        private final List<List<File>> calls = new ArrayList<>();
        private final List<String> downloadUrls = new ArrayList<>();
        private final List<File> tempFiles = new ArrayList<>();
        private byte[] remoteImage;
        private boolean vision = true;

        private TestableSupport(Path tempDir) {
            this.tempDir = tempDir;
        }

        @Override
        boolean visionAvailable() {
            return vision;
        }

        @Override
        String describeImagesWithAI(List<File> files, String askContent) {
            calls.add(new ArrayList<>(files));
            return "截图文字 ABC";
        }

        @Override
        File createTempFile(String filename) {
            File file = tempDir.resolve(filename).toFile();
            tempFiles.add(file);
            return file;
        }

        @Override
        File downloadImage(String url, File target) throws IOException {
            downloadUrls.add(url);
            if (remoteImage == null) throw new IOException("No remote image in test");
            Files.write(target.toPath(), remoteImage);
            return target;
        }
    }
}
