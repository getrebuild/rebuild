/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.vector;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.aibot2.Config;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.poi.common.usermodel.PictureType;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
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
    void filtersBlankAndDuplicateImages() throws Exception {
        Path docx = tempDir.resolve("with-blank.docx");
        createDocx(docx, "合同正文", createBlankPng(40, 107, Color.WHITE), createPng(40));

        TestableSupport support = new TestableSupport(tempDir);
        File imagesDir = tempDir.resolve("AIBOT_KBS/kb3").toFile();
        DocumentContentParser.ParsedContent result = new DocumentContentParser(support, imagesDir).parse(
                docx.toFile(), Config.TIKA.detect(docx.toFile()));

        assertTrue(result.text.contains("合同正文"));
        assertTrue(result.text.contains("截图文字 ABC"));
        assertEquals(1, result.successCount);
        assertTrue(result.complete);
        assertEquals(1, support.calls.size());
        assertEquals(1, support.calls.get(0).size());
        assertEquals(1, imageFiles(imagesDir).size());
        assertTempFilesCleaned(support);
    }

    @Test
    void deduplicatesSameImageAndWritesManifest() throws Exception {
        Path markdown = tempDir.resolve("dup.md");
        Files.write(markdown, ("# 操作手册\n\n![界面截图](https://example.com/a.png)\n\n"
                + "![界面截图2](https://example.com/b.png)")
                .getBytes(StandardCharsets.UTF_8));

        TestableSupport support = new TestableSupport(tempDir);
        support.describeResponse = "图片1：截图文字 ABC";
        support.remoteImage = createPng(30);
        File imagesDir = tempDir.resolve("AIBOT_KBS/kb4").toFile();
        DocumentContentParser.ParsedContent result = new DocumentContentParser(support, imagesDir).parse(
                markdown.toFile(), Config.TIKA.detect(markdown.toFile()));

        assertEquals(1, result.successCount);
        assertEquals(1, support.calls.size());
        assertEquals(1, support.calls.get(0).size());
        List<File> persisted = imageFiles(imagesDir);
        assertEquals(1, persisted.size());

        File manifest = new File(imagesDir, "images.json");
        assertTrue(manifest.isFile());
        JSONArray entries = JSON.parseArray(
                new String(Files.readAllBytes(manifest.toPath()), StandardCharsets.UTF_8));
        assertEquals(1, entries.size());
        JSONObject entry = entries.getJSONObject(0);
        assertEquals(persisted.get(0).getName(), entry.getString("file"));
        assertEquals("截图文字 ABC", entry.getString("description"));
        assertTempFilesCleaned(support);
    }

    @Test
    void marksOriginalPdfPages() throws Exception {
        Path pdf = tempDir.resolve("patient.pdf");
        createPdf(pdf, "patient page one", "patient page two");

        TestableSupport support = new TestableSupport(tempDir);
        File imagesDir = tempDir.resolve("AIBOT_KBS/kb5").toFile();
        DocumentContentParser.ParsedContent result = new DocumentContentParser(support, imagesDir).parse(
                pdf.toFile(), Config.TIKA.detect(pdf.toFile()));

        String page1 = String.format(VectorData.SOURCE_PAGE_MARKER, 1);
        String page2 = String.format(VectorData.SOURCE_PAGE_MARKER, 2);
        assertTrue(result.text.contains(page1));
        assertTrue(result.text.contains("patient page one"));
        assertTrue(result.text.contains(page2));
        assertTrue(result.text.contains("patient page two"));
        assertTrue(result.text.indexOf(page1) < result.text.indexOf(page2));
    }

    @Test
    void detectsUsefulImages() throws Exception {
        File blank = writeTemp("blank.png", createBlankPng(40, 107, Color.WHITE));
        File gradient = writeTemp("gradient.jpg", createGradientJpg(313, 155));
        File screenshot = writeTemp("shot.png", createPng(50));

        assertFalse(AibotFileSupport.isUsefulImage(blank));
        assertFalse(AibotFileSupport.isUsefulImage(gradient));
        assertTrue(AibotFileSupport.isUsefulImage(screenshot));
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

    private static List<File> imageFiles(File imagesDir) {
        File[] files = imagesDir.listFiles(file -> file.isFile() && !"images.json".equals(file.getName()));
        return files == null ? new ArrayList<>() : java.util.Arrays.asList(files);
    }

    private File writeTemp(String name, byte[] bytes) throws IOException {
        Path file = tempDir.resolve(name);
        Files.write(file, bytes);
        return file.toFile();
    }

    private static void assertTempFilesCleaned(TestableSupport support) {
        assertTrue(support.tempFiles.stream().noneMatch(File::exists));
    }

    private void createDocx(Path path, String bodyText) throws Exception {
        createDocx(path, bodyText, createPng(40));
    }

    private static void createPdf(Path path, String... pages) throws Exception {
        try (PDDocument document = new PDDocument()) {
            for (String text : pages) {
                PDPage page = new PDPage();
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    content.beginText();
                    content.setFont(PDType1Font.HELVETICA, 12);
                    content.newLineAtOffset(50, 700);
                    content.showText(text);
                    content.endText();
                }
            }
            document.save(path.toFile());
        }
    }

    private void createDocx(Path path, String bodyText, byte[]... pictures) throws Exception {
        try (XWPFDocument document = new XWPFDocument()) {
            XWPFParagraph paragraph = document.createParagraph();
            paragraph.createRun().setText(bodyText);
            for (int i = 0; i < pictures.length; i++) {
                paragraph.createRun().addPicture(new ByteArrayInputStream(pictures[i]),
                        PictureType.PNG, "screenshot" + i + ".png", 320, 180);
            }
            document.write(Files.newOutputStream(path));
        }
    }

    private static byte[] createBlankPng(int width, int height, Color color) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(color);
            graphics.fillRect(0, 0, width, height);
        } finally {
            graphics.dispose();
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }

    private static byte[] createGradientJpg(int width, int height) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int level = 200 + (x + y) * 50 / width;
                image.setRGB(x, y, new Color(255, Math.min(255, level), 0).getRGB());
            }
        }
        // 模拟 PDF 抽取的装饰图：画面本身是渐变色块，仅左边缘有一条边框像素
        for (int y = 0; y < height; y++) {
            image.setRGB(0, y, Color.DARK_GRAY.getRGB());
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "jpg", output);
        return output.toByteArray();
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
        private String describeResponse = "截图文字 ABC";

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
            return describeResponse;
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
