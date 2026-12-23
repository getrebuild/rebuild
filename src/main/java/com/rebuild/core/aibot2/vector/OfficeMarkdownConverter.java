/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.vector;

import org.apache.commons.lang3.StringUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.util.ArrayList;
import java.util.List;

/**
 * Office 文档 XHTML 转 Markdown，保留标题、表格和幻灯片边界，供知识库按结构分片。
 *
 * @author Zixin
 * @since 2026/12/6
 */
class OfficeMarkdownConverter {

    private static final int MAX_HEADING_LEVEL = 4;
    private static final int MAX_SLIDE_TITLE = 80;

    private OfficeMarkdownConverter() {
    }

    static boolean isOfficeDocument(String mimeType) {
        if (StringUtils.isBlank(mimeType)) return false;
        return mimeType.contains("officedocument")
                || "application/msword".equals(mimeType)
                || "application/vnd.ms-excel".equals(mimeType)
                || "application/vnd.ms-powerpoint".equals(mimeType)
                || mimeType.startsWith("application/vnd.oasis.opendocument.");
    }

    static String convert(String xhtml) {
        if (StringUtils.isBlank(xhtml)) return null;

        Document doc = Jsoup.parse(xhtml);
        Element body = doc.body();
        if (body == null) return null;

        StringBuilder md = new StringBuilder();
        appendBlocks(body, md, new int[]{0});

        String text = md.toString().replaceAll("\\n{3,}", "\n\n").trim();
        return StringUtils.isBlank(text) ? null : text;
    }

    private static void appendBlocks(Element parent, StringBuilder md, int[] slideNo) {
        for (Element child : parent.children()) {
            String tag = child.tagName();

            if (child.hasClass("slide-content")) {
                appendSlide(child, md, slideNo);
            } else if (child.hasClass("slide-master-content")
                    || child.hasClass("slide-notes")
                    || child.hasClass("embedded")) {
                // 版式、备注和缩略图不参与索引
            } else if (tag.matches("h[1-6]")) {
                appendHeading(child.text(), Integer.parseInt(tag.substring(1)), md);
            } else if ("table".equals(tag)) {
                appendTable(child, md);
            } else if ("p".equals(tag)) {
                appendParagraph(child.text(), md);
            } else {
                appendBlocks(child, md, slideNo);
            }
        }
    }

    /**
     * 每页幻灯片输出一个二级标题（取首个段落为标题）加正文。
     */
    private static void appendSlide(Element slide, StringBuilder md, int[] slideNo) {
        slideNo[0]++;
        String[] title = new String[]{null};
        StringBuilder body = new StringBuilder();
        collectSlideBlocks(slide, body, title);

        String heading = title[0];
        if (StringUtils.isBlank(heading)) {
            heading = "幻灯片 " + slideNo[0];
        }
        appendHeading(heading, 1, md);
        md.append(body);
    }

    private static void collectSlideBlocks(Element parent, StringBuilder body, String[] title) {
        for (Element child : parent.children()) {
            String tag = child.tagName();

            if (child.hasClass("slide-master-content")
                    || child.hasClass("slide-notes")
                    || child.hasClass("embedded")) {
                continue;
            }
            if ("table".equals(tag)) {
                appendTable(child, body);
            } else if ("p".equals(tag)) {
                String text = clean(child.text());
                if (text.isEmpty()) continue;
                if (title[0] == null && text.length() <= MAX_SLIDE_TITLE) {
                    title[0] = text;
                } else {
                    body.append(text).append("\n\n");
                }
            } else {
                collectSlideBlocks(child, body, title);
            }
        }
    }

    private static void appendHeading(String text, int level, StringBuilder md) {
        String heading = clean(text);
        if (heading.isEmpty()) return;

        int mark = Math.min(level + 1, MAX_HEADING_LEVEL);
        md.append("\n\n").append(StringUtils.repeat('#', mark)).append(' ')
                .append(heading).append("\n\n");
    }

    private static void appendParagraph(String text, StringBuilder md) {
        String paragraph = clean(text);
        if (paragraph.isEmpty()) return;
        md.append(paragraph).append("\n\n");
    }

    private static void appendTable(Element table, StringBuilder md) {
        Elements rows = tableRows(table);
        if (rows.isEmpty()) return;

        List<String> heads = tableCells(rows.get(0));
        if (heads.isEmpty()) return;

        md.append("\n\n| ").append(String.join(" | ", heads)).append(" |\n");
        md.append("|");
        for (int i = 0; i < heads.size(); i++) md.append(" --- |");
        md.append("\n");

        for (int i = 1; i < rows.size(); i++) {
            List<String> cells = tableCells(rows.get(i));
            if (cells.isEmpty()) continue;
            while (cells.size() < heads.size()) cells.add("");
            if (cells.size() > heads.size()) cells = cells.subList(0, heads.size());
            md.append("| ").append(String.join(" | ", cells)).append(" |\n");
        }
        md.append("\n");
    }

    private static Elements tableRows(Element table) {
        Elements rows = new Elements();
        for (Element child : table.children()) {
            String tag = child.tagName();
            if ("thead".equals(tag) || "tbody".equals(tag) || "tfoot".equals(tag)) {
                rows.addAll(child.children());
            } else if ("tr".equals(tag)) {
                rows.add(child);
            }
        }
        return rows;
    }

    private static List<String> tableCells(Element row) {
        List<String> cells = new ArrayList<>();
        for (Element cell : row.children()) {
            String tag = cell.tagName();
            if (!"td".equals(tag) && !"th".equals(tag)) continue;
            cells.add(clean(cell.text()).replace("|", "\\|"));
        }
        return cells;
    }

    private static String clean(String text) {
        if (text == null) return "";
        return text.replace('\r', ' ').replace('\n', ' ')
                .replaceAll("\\s{2,}", " ").trim();
    }
}
