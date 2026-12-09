/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.vector;

import com.rebuild.core.aibot2.Config;
import org.apache.poi.sl.usermodel.Placeholder;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xslf.usermodel.SlideLayout;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFSlideLayout;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFStyle;
import org.apache.poi.xwpf.usermodel.XWPFStyles;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTStyle;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STStyleType;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

class OfficeMarkdownConverterTest {

    @TempDir
    Path tempDir;

    @Test
    void preservesOfficeStructure() throws Exception {
        File imagesDir = tempDir.resolve("images").toFile();

        Path docx = tempDir.resolve("probe.docx");
        createDocx(docx);
        String docxText = parse(docx, imagesDir);
        assertTrue(docxText.contains("## 报销制度"));
        assertTrue(docxText.contains("| 城市 | 标准 |"));

        Path xlsx = tempDir.resolve("probe.xlsx");
        createXlsx(xlsx);
        String xlsxText = parse(xlsx, imagesDir);
        assertTrue(xlsxText.contains("## 报价规则"));
        assertTrue(xlsxText.contains("## 差旅标准"));
        assertTrue(xlsxText.contains("| 产品 | 价格 |"));

        Path pptx = tempDir.resolve("probe.pptx");
        createPptx(pptx);
        String pptxText = parse(pptx, imagesDir);
        assertTrue(pptxText.contains("## 第二季度目标"));
        assertTrue(pptxText.contains("新增客户 20 家"));
    }

    private static String parse(Path path, File imagesDir) throws Exception {
        File file = path.toFile();
        return new DocumentContentParser(new AibotFileSupport(), imagesDir)
                .parse(file, Config.TIKA.detect(file)).text;
    }

    private static void createDocx(Path path) throws Exception {
        try (XWPFDocument document = new XWPFDocument()) {
            XWPFStyles styles = document.createStyles();
            CTStyle ctStyle = CTStyle.Factory.newInstance();
            ctStyle.setStyleId("Heading1");
            ctStyle.addNewName().setVal("heading 1");
            ctStyle.setType(STStyleType.PARAGRAPH);
            styles.addStyle(new XWPFStyle(ctStyle));

            XWPFParagraph h1 = document.createParagraph();
            h1.setStyle("Heading1");
            h1.createRun().setText("报销制度");

            XWPFParagraph p1 = document.createParagraph();
            p1.createRun().setText("差旅报销需在出差结束后 7 天内提交。");

            XWPFParagraph h2 = document.createParagraph();
            h2.setStyle("Heading1");
            h2.createRun().setText("住宿标准");

            XWPFTable table = document.createTable(2, 2);
            XWPFTableRow header = table.getRow(0);
            header.getCell(0).setText("城市");
            header.getCell(1).setText("标准");

            XWPFTableRow row = table.getRow(1);
            row.getCell(0).setText("上海");
            row.getCell(1).setText("500 元/晚");

            document.write(Files.newOutputStream(path));
        }
    }

    private static void createXlsx(Path path) throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("报价规则");
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("产品");
            header.createCell(1).setCellValue("价格");
            Row row = sheet.createRow(1);
            row.createCell(0).setCellValue("标准版");
            row.createCell(1).setCellValue(10000);

            Sheet sheet2 = workbook.createSheet("差旅标准");
            Row header2 = sheet2.createRow(0);
            header2.createCell(0).setCellValue("城市");
            header2.createCell(1).setCellValue("住宿");
            Row row2 = sheet2.createRow(1);
            row2.createCell(0).setCellValue("北京");
            row2.createCell(1).setCellValue(600);

            workbook.write(Files.newOutputStream(path));
        }
    }

    private static void createPptx(Path path) throws Exception {
        try (XMLSlideShow ppt = new XMLSlideShow()) {
            XSLFSlideLayout layout = ppt.getSlideMasters().get(0)
                    .getLayout(SlideLayout.TITLE_AND_CONTENT);
            XSLFSlide slide = ppt.createSlide(layout);
            for (XSLFShape shape : slide.getShapes()) {
                if (shape instanceof XSLFTextShape) {
                    XSLFTextShape text = (XSLFTextShape) shape;
                    if (text.getTextType() == Placeholder.TITLE) {
                        text.setText("第二季度目标");
                    } else {
                        text.setText("新增客户 20 家\n回款率提升到 90%");
                    }
                }
            }
            ppt.write(Files.newOutputStream(path));
        }
    }
}
