/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.knowledge;

import cn.devezhao.commons.ObjectUtils;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import com.rebuild.core.aibot2.AibotAgent;
import com.rebuild.core.aibot2.Config;
import com.rebuild.core.aibot2.Prompts;
import com.rebuild.core.aibot2.vector.VectorData;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.md.MarkdownUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * @author devezhao
 * @since 2026/12/5
 */
@Slf4j
public class WikiCompiler {

    public static final String PAGE_TYPE_INDEX = "INDEX";
    public static final String PAGE_TYPE_PAGE = "PAGE";

    /** 单份资料上限，与文档解析缓冲一致 */
    public static final int MAX_SOURCE_LENGTH = VectorData.MAX_DOCUMENT_LENGTH;

    // 单批资料上限，只决定分批粒度，不是总量限制
    private static final int MAX_BATCH_SOURCE = 120_000;
    private static final int MAX_BATCH_SECTIONS = 60;
    private static final int MAX_BATCH_PAGES = 20;
    private static final int SECTION_SIZE = 6000;
    private static final int MAX_OUTLINE_INPUT = 24_000;
    private static final int MAX_OUTLINE_EXCERPT = 120;
    // 单页输入至少容纳两个满长资料段（2 × SECTION_SIZE）及页头
    private static final int MAX_PAGE_INPUT = 16_000;
    // 与页面读取上限一致，避免存了读不到
    public static final int MAX_PAGE_CONTENT = 8_000;
    private static final int MAX_TITLE = 200;
    private static final int MAX_SUMMARY = 500;
    private static final int MAX_KEYWORDS = 1000;
    private static final int MAX_LINKS = 10;
    private static final int MAX_LINK_LENGTH = 80;
    private static final int MAX_CONSECUTIVE_FAILURES = 3;
    private static final Pattern SOURCE_PAGE_MARKER = Pattern.compile("\\[\\[__RB_PAGE:(\\d+)__]]");

    public static List<WikiPageDraft> compile(String knowledgeName, String sourceType, String content) {
        List<ChunkStrategy.Chunk> sections = segment(sourceType, content);
        if (sections.isEmpty()) return new ArrayList<>();

        List<List<ChunkStrategy.Chunk>> batches = splitBatches(sections);
        Set<String> usedTitles = new LinkedHashSet<>();
        List<WikiPageDraft> pages = new ArrayList<>();
        for (int i = 0; i < batches.size(); i++) {
            List<WikiPageDraft> batchPages = compileBatch(knowledgeName, batches.get(i), usedTitles);
            pages.addAll(batchPages);
            log.info("Wiki batch compiled: {}/{}, pages={}",
                    i + 1, batches.size(), batchPages.size());
        }
        if (pages.isEmpty()) {
            return new ArrayList<>();
        }

        // 链接以全部页面为准，避免分批后跨批链接被丢弃
        Set<String> pageTitles = new LinkedHashSet<>();
        for (WikiPageDraft page : pages) pageTitles.add(page.getTitle());
        for (WikiPageDraft page : pages) {
            page.getLinks().remove(page.getTitle());
            page.getLinks().retainAll(pageTitles);
        }

        List<WikiPageDraft> all = new ArrayList<>(buildIndexPages(knowledgeName, pages, usedTitles));
        all.addAll(pages);

        int pageIndex = 1;
        for (WikiPageDraft page : all) {
            page.setPageIndex(pageIndex++);
        }
        return all;
    }

    /**
     * 按字符数和段数分批，避免单批资料超过大纲和单页编译的请求预算。
     */
    private static List<List<ChunkStrategy.Chunk>> splitBatches(List<ChunkStrategy.Chunk> sections) {
        List<List<ChunkStrategy.Chunk>> batches = new ArrayList<>();
        List<ChunkStrategy.Chunk> current = new ArrayList<>();
        int currentSize = 0;
        for (ChunkStrategy.Chunk section : sections) {
            int size = StringUtils.defaultString(section.getContent()).length();
            if (!current.isEmpty()
                    && (current.size() >= MAX_BATCH_SECTIONS || currentSize + size > MAX_BATCH_SOURCE)) {
                batches.add(current);
                current = new ArrayList<>();
                currentSize = 0;
            }
            current.add(section);
            currentSize += size;
        }
        if (!current.isEmpty()) batches.add(current);
        return batches;
    }

    static List<ChunkStrategy.Chunk> segment(String sourceType, String content) {
        if (StringUtils.isBlank(content)) return new ArrayList<>();
        Matcher matcher = SOURCE_PAGE_MARKER.matcher(content);
        if (!matcher.find()) {
            return KnowledgeBuilder.chooseStrategy(sourceType, content).chunk(content, SECTION_SIZE);
        }

        ChunkStrategy strategy = KnowledgeBuilder.chooseStrategy(sourceType, content);
        List<ChunkStrategy.Chunk> chunks = new ArrayList<>();
        int page = ObjectUtils.toInt(matcher.group(1), 0);
        String leading = content.substring(0, matcher.start()).trim();
        int blockStart = matcher.end();
        boolean firstBlock = true;
        while (true) {
            boolean hasNext = matcher.find();
            int blockEnd = hasNext ? matcher.start() : content.length();
            String block = content.substring(blockStart, blockEnd).trim();
            if (firstBlock && StringUtils.isNotBlank(leading)) {
                block = StringUtils.isBlank(block) ? leading : leading + "\n" + block;
            }
            if (StringUtils.isNotBlank(block)) {
                for (ChunkStrategy.Chunk chunk : strategy.chunk(block, SECTION_SIZE)) {
                    chunk.setSourcePage(page);
                    chunks.add(chunk);
                }
            }
            if (!hasNext) break;
            firstBlock = false;
            page = ObjectUtils.toInt(matcher.group(1), 0);
            blockStart = matcher.end();
        }
        return chunks;
    }

    private static List<WikiPageDraft> compileBatch(String knowledgeName, List<ChunkStrategy.Chunk> sections,
                                                    Set<String> usedTitles) {
        if (Config.availableAiBot()) {
            try {
                return compileByAi(knowledgeName, sections, usedTitles);
            } catch (Exception ex) {
                log.warn("Wiki compile by AI failed, fallback to raw pages : {}",
                        CommonsUtils.getRootMessage(ex));
            }
        }
        return fallbackPages(sections, usedTitles);
    }

    private static List<WikiPageDraft> compileByAi(String knowledgeName, List<ChunkStrategy.Chunk> sections,
                                                   Set<String> usedTitles) {
        List<OutlinePage> outline = buildOutline(knowledgeName, sections, usedTitles);
        if (outline.isEmpty()) throw new IllegalStateException("Empty wiki outline");

        Set<String> pageTitles = new LinkedHashSet<>();
        for (OutlinePage op : outline) pageTitles.add(op.title);

        List<WikiPageDraft> pages = new ArrayList<>();
        int consecutiveFailures = 0;
        for (int i = 0; i < outline.size(); i++) {
            OutlinePage op = outline.get(i);
            List<ChunkStrategy.Chunk> assigned = new ArrayList<>();
            for (Integer idx : op.sections) {
                if (idx >= 0 && idx < sections.size()) assigned.add(sections.get(idx));
            }
            if (assigned.isEmpty()) continue;

            if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                log.warn("Wiki page compile skipped after failures, fallback to raw pages : {}", op.title);
                pages.addAll(fallbackPagesFor(op, assigned, usedTitles));
                continue;
            }

            int fit = fitSectionCount(knowledgeName, op.title, op.summary, assigned, pageTitles);
            List<ChunkStrategy.Chunk> head = new ArrayList<>(assigned.subList(0, fit));
            List<ChunkStrategy.Chunk> tail = fit < assigned.size()
                    ? new ArrayList<>(assigned.subList(fit, assigned.size())) : new ArrayList<>();

            try {
                pages.add(compilePage(knowledgeName, op, head, pageTitles));
                consecutiveFailures = 0;
            } catch (Exception ex) {
                consecutiveFailures++;
                log.warn("Wiki page compile failed ({}), fallback : {}", op.title,
                        CommonsUtils.getRootMessage(ex));
                pages.addAll(fallbackPagesFor(op, head, usedTitles));
            }

            // 单页请求放不下的剩余资料直接按原文分页，不再占用一次 AI 请求
            if (!tail.isEmpty()) {
                log.warn("Wiki page input overflow, fallback to raw pages : {} (sections={})",
                        op.title, tail.size());
                pages.addAll(fallbackPagesFor(op, tail, usedTitles));
            }
        }

        if (pages.isEmpty()) throw new IllegalStateException("No wiki page compiled");
        return pages;
    }

    private static List<OutlinePage> buildOutline(String knowledgeName, List<ChunkStrategy.Chunk> sections,
                                                  Set<String> usedTitles) {
        String input = buildOutlineInput(knowledgeName, sections);
        String resp = chat(Prompts.get("wiki-outline"), input);
        JSONObject json = parseJson(resp);
        JSONArray arr = json.getJSONArray("pages");
        if (CollectionUtils.isEmpty(arr)) return new ArrayList<>();

        Map<String, OutlinePage> pages = new LinkedHashMap<>();
        Set<Integer> assigned = new HashSet<>();
        for (int i = 0; i < arr.size() && pages.size() < MAX_BATCH_PAGES; i++) {
            JSONObject item = arr.getJSONObject(i);
            if (item == null) continue;

            String title = uniqueTitle(sanitizeTitle(item.getString("title"), "未命名页面"), usedTitles);
            usedTitles.add(title);
            String summary = StringUtils.abbreviate(
                    MarkdownUtils.cleanMarks(StringUtils.defaultString(item.getString("summary"))), MAX_SUMMARY);
            List<Integer> idxs = new ArrayList<>();
            JSONArray sectionsArr = item.getJSONArray("sections");
            if (sectionsArr != null) {
                for (Object o : sectionsArr) {
                    int idx = ObjectUtils.toInt(o, -1);
                    if (idx < 0 || idx >= sections.size()) continue;
                    if (!idxs.contains(idx)) idxs.add(idx);
                    assigned.add(idx);
                }
            }
            pages.put(title, new OutlinePage(title, summary, idxs));
        }

        if (pages.isEmpty()) return new ArrayList<>();

        // 大纲未覆盖的资料段新建补充页；页数已满时追加到最后一页
        List<OutlinePage> outline = new ArrayList<>(pages.values());
        List<Integer> leftovers = new ArrayList<>();
        for (int i = 0; i < sections.size(); i++) {
            if (!assigned.contains(i)) leftovers.add(i);
        }
        if (!leftovers.isEmpty()) {
            if (outline.size() < MAX_BATCH_PAGES) {
                String title = uniqueTitle("补充资料", usedTitles);
                usedTitles.add(title);
                outline.add(new OutlinePage(title, "大纲未覆盖的资料补充",
                        new ArrayList<>(leftovers)));
            } else {
                OutlinePage last = outline.get(outline.size() - 1);
                last.sections.addAll(leftovers);
            }
        }
        return outline;
    }

    private static String buildOutlineInput(String knowledgeName, List<ChunkStrategy.Chunk> sections) {
        StringBuilder sb = new StringBuilder();
        sb.append("知识库：").append(StringUtils.defaultString(knowledgeName)).append("\n");
        sb.append("资料段数：").append(sections.size()).append("\n\n");

        for (int i = 0; i < sections.size(); i++) {
            ChunkStrategy.Chunk chunk = sections.get(i);
            String title = StringUtils.defaultIfBlank(chunk.getTitle(), "资料 " + (i + 1));
            String excerpt = StringUtils.abbreviate(
                    MarkdownUtils.cleanMarks(StringUtils.defaultString(chunk.getContent())), MAX_OUTLINE_EXCERPT);
            String line = String.format("[%d] %s\n%s\n\n", i, title, excerpt);
            if (sb.length() + line.length() > MAX_OUTLINE_INPUT) break;
            sb.append(line);
        }
        return sb.toString();
    }

    private static WikiPageDraft compilePage(String knowledgeName, OutlinePage plan,
                                             List<ChunkStrategy.Chunk> assigned, Set<String> pageTitles) {
        String input = buildPageInput(knowledgeName, plan, assigned, pageTitles);
        String resp = chat(Prompts.get("wiki-page"), input);
        JSONObject json = parseJson(resp);

        String content = StringUtils.defaultString(json.getString("content")).trim();
        if (StringUtils.isBlank(content)) throw new IllegalStateException("Empty page content");
        if (content.length() > MAX_PAGE_CONTENT) {
            content = StringUtils.abbreviate(content, MAX_PAGE_CONTENT) + "\n\n...";
        }

        String summary = StringUtils.abbreviate(
                MarkdownUtils.cleanMarks(StringUtils.defaultString(
                        StringUtils.defaultIfBlank(json.getString("summary"), plan.summary))),
                MAX_SUMMARY);

        Set<String> links = new LinkedHashSet<>();
        collectLinks(links, json.getJSONArray("links"));
        collectLinksFromContent(links, content);
        links.remove(plan.title);

        List<String> keywords = mergeKeywords(
                TextChunkStrategy.extractKeywords(plan.title + "\n" + summary + "\n" + content),
                json.getJSONArray("keywords"));

        Set<Integer> pages = new TreeSet<>();
        for (ChunkStrategy.Chunk section : assigned) {
            if (section.getSourcePage() > 0) pages.add(section.getSourcePage());
        }
        WikiPageDraft page = new WikiPageDraft(plan.title, summary, content, keywords,
                new ArrayList<>(links), PAGE_TYPE_PAGE);
        page.setSourcePages(new ArrayList<>(pages));
        return page;
    }

    private static String buildPageInput(String knowledgeName, OutlinePage plan,
                                         List<ChunkStrategy.Chunk> assigned, Set<String> pageTitles) {
        StringBuilder sb = new StringBuilder(
                buildPageHeader(knowledgeName, plan.title, plan.summary, pageTitles));
        for (ChunkStrategy.Chunk chunk : assigned) {
            sb.append(buildSectionPart(chunk));
        }
        return sb.toString();
    }

    /**
     * 单页请求最多容纳几个资料段，超出的部分转原文分页。
     */
    private static int fitSectionCount(String knowledgeName, String title, String summary,
                                       List<ChunkStrategy.Chunk> sections, Set<String> pageTitles) {
        int remaining = MAX_PAGE_INPUT - buildPageHeader(knowledgeName, title, summary, pageTitles).length();
        int count = 0;
        for (ChunkStrategy.Chunk section : sections) {
            int partLength = buildSectionPart(section).length();
            if (count > 0 && partLength > remaining) break;
            remaining -= partLength;
            count++;
        }
        return Math.max(1, count);
    }

    private static String buildPageHeader(String knowledgeName, String title, String summary,
                                          Set<String> pageTitles) {
        StringBuilder sb = new StringBuilder();
        sb.append("知识库：").append(StringUtils.defaultString(knowledgeName)).append("\n");
        sb.append("页面标题：").append(title).append("\n");
        if (StringUtils.isNotBlank(summary)) sb.append("页面摘要：").append(summary).append("\n");
        sb.append("可引用页面：").append(StringUtils.join(pageTitles, "、")).append("\n\n");
        sb.append("资料：\n");
        return sb.toString();
    }

    private static String buildSectionPart(ChunkStrategy.Chunk chunk) {
        String title = StringUtils.defaultIfBlank(chunk.getTitle(), "资料");
        return "【" + title + "】\n" + StringUtils.defaultString(chunk.getContent()) + "\n\n";
    }

    private static List<WikiPageDraft> fallbackPages(List<ChunkStrategy.Chunk> sections,
                                                     Set<String> usedTitles) {
        List<WikiPageDraft> pages = new ArrayList<>();
        StringBuilder content = new StringBuilder();
        Set<Integer> sourcePages = new TreeSet<>();
        String title = null;
        for (ChunkStrategy.Chunk section : sections) {
            String text = StringUtils.defaultString(section.getContent()).trim();
            if (StringUtils.isBlank(text)) continue;

            if (content.length() > 0 && content.length() + text.length() + 2 > MAX_PAGE_CONTENT) {
                addFallbackPage(pages, title, content.toString(), sourcePages, usedTitles);
                content.setLength(0);
                sourcePages.clear();
                title = null;
            }
            if (title == null) title = StringUtils.trimToNull(section.getTitle());
            if (section.getSourcePage() > 0) sourcePages.add(section.getSourcePage());
            content.append(text).append("\n\n");
        }
        if (content.length() > 0) {
            addFallbackPage(pages, title, content.toString(), sourcePages, usedTitles);
        }
        return pages;
    }

    private static void addFallbackPage(List<WikiPageDraft> pages, String title, String content,
                                        Set<Integer> sourcePages, Set<String> usedTitles) {
        String text = content.trim();
        if (StringUtils.isBlank(text)) return;
        if (text.length() > MAX_PAGE_CONTENT) {
            text = StringUtils.abbreviate(text, MAX_PAGE_CONTENT) + "\n\n...";
        }

        String unique = uniqueTitle(sanitizeTitle(title, "资料 " + (pages.size() + 1)), usedTitles);
        usedTitles.add(unique);
        String summary = StringUtils.abbreviate(MarkdownUtils.cleanMarks(text), 120);
        List<String> keywords = TextChunkStrategy.extractKeywords(unique + "\n" + text);
        WikiPageDraft page = new WikiPageDraft(unique, summary, text, keywords, new ArrayList<>(),
                PAGE_TYPE_PAGE);
        page.setSourcePages(new ArrayList<>(sourcePages));
        pages.add(page);
    }

    /**
     * 页面资料过多或 LLM 编译失败时，按原文分段生成页面，避免静默丢失资料。
     */
    private static List<WikiPageDraft> fallbackPagesFor(OutlinePage plan,
                                                        List<ChunkStrategy.Chunk> assigned,
                                                        Set<String> usedTitles) {
        List<WikiPageDraft> rawPages = fallbackPages(assigned, usedTitles);
        if (rawPages.isEmpty()) return rawPages;

        List<WikiPageDraft> pages = new ArrayList<>();
        for (int i = 0; i < rawPages.size(); i++) {
            WikiPageDraft raw = rawPages.get(i);
            String base = i == 0 ? plan.title : plan.title + " " + (i + 1);
            String title = uniqueTitle(sanitizeTitle(base, plan.title), usedTitles);
            usedTitles.add(title);
            WikiPageDraft page = new WikiPageDraft(title, raw.getSummary(), raw.getContent(),
                    raw.getKeywords(), raw.getLinks(), raw.getPageType());
            page.setSourcePages(raw.getSourcePages());
            pages.add(page);
        }
        return pages;
    }

    /**
     * 目录页按读取上限分页，只列页面标题，避免页数多时目录被截断。
     */
    private static List<WikiPageDraft> buildIndexPages(String knowledgeName, List<WikiPageDraft> pages,
                                                       Set<String> usedTitles) {
        String name = StringUtils.defaultIfBlank(knowledgeName, "知识库");
        List<WikiPageDraft> indexes = new ArrayList<>();
        StringBuilder rows = new StringBuilder();

        for (WikiPageDraft page : pages) {
            String row = indexRow(page.title);
            int pageNo = indexes.size() + 1;
            int headerLength = buildIndexHeader(name, pages.size(), pageNo).length();
            if (rows.length() > 0 && headerLength + rows.length() + row.length() > MAX_PAGE_CONTENT) {
                indexes.add(createIndexPage(name, pages.size(), pageNo, rows.toString(), usedTitles));
                rows.setLength(0);
            }
            rows.append(row);
        }

        indexes.add(createIndexPage(name, pages.size(), indexes.size() + 1, rows.toString(), usedTitles));
        return indexes;
    }

    private static WikiPageDraft createIndexPage(String name, int totalPages, int pageNo,
                                                 String rows, Set<String> usedTitles) {
        String title = pageNo == 1 ? name + " 目录" : name + " 目录（" + pageNo + "）";
        title = uniqueTitle(sanitizeTitle(title, "知识库目录"), usedTitles);
        usedTitles.add(title);

        String content = buildIndexHeader(name, totalPages, pageNo) + rows;
        List<String> keywords = TextChunkStrategy.extractKeywords(name + " 目录 索引 导航");
        return new WikiPageDraft(title,
                "知识库目录，共 " + totalPages + " 个页面（第 " + pageNo + " 页）",
                content, keywords, extractLinks(content), PAGE_TYPE_INDEX);
    }

    private static String buildIndexHeader(String name, int totalPages, int pageNo) {
        return "# " + name + "\n\n"
                + "共 " + totalPages + " 个页面（第 " + pageNo + " 页）。\n\n"
                + "| 页面 |\n| --- |\n";
    }

    private static String indexRow(String title) {
        return "| [[" + title.replace("|", "\\|") + "]] |\n";
    }

    private static List<String> extractLinks(String content) {
        Set<String> links = new LinkedHashSet<>();
        collectLinksFromContent(links, content == null ? "" : content);
        return new ArrayList<>(links);
    }

    private static String chat(String systemPrompt, String userInput) {
        ChatCompletionCreateParams params = Config.createBuilder(systemPrompt, AibotAgent.defaultAgent())
                .addUserMessage(userInput)
                .build();
        ChatCompletion resp = Config.getClient().chat().completions().create(params);
        return resp.choices().get(0).message().content().orElse("");
    }

    private static JSONObject parseJson(String text) {
        if (StringUtils.isBlank(text)) throw new IllegalStateException("Empty AI response");

        String json = text.trim();
        int start = json.indexOf('{');
        int end = json.lastIndexOf('}');
        if (start < 0 || end <= start) throw new IllegalStateException("Invalid AI response");
        return JSON.parseObject(json.substring(start, end + 1));
    }

    private static void collectLinks(Set<String> links, JSONArray arr) {
        if (arr == null) return;
        for (Object o : arr) {
            String link = o == null ? null : StringUtils.trimToNull(o.toString());
            if (link != null && links.size() < MAX_LINKS) {
                links.add(StringUtils.abbreviate(link, MAX_LINK_LENGTH));
            }
        }
    }

    private static void collectLinksFromContent(Set<String> links, String content) {
        String[] found = StringUtils.substringsBetween(content, "[[", "]]");
        if (found == null) return;

        for (String link : found) {
            if (links.size() >= MAX_LINKS) break;
            link = StringUtils.trimToNull(link);
            if (link != null) links.add(StringUtils.abbreviate(link, MAX_LINK_LENGTH));
        }
    }

    private static List<String> mergeKeywords(List<String> base, JSONArray aiKeywords) {
        Set<String> seen = new HashSet<>();
        List<String> merged = new ArrayList<>();
        int length = 0;

        List<String> all = new ArrayList<>(base);
        if (aiKeywords != null) {
            for (Object o : aiKeywords) {
                if (o != null) all.add(o.toString());
            }
        }
        for (String source : all) {
            String kw = StringUtils.trimToNull(source);
            if (kw == null || kw.length() < 2 || kw.length() > 30) continue;
            if (!seen.add(kw.toLowerCase())) continue;
            if (length + kw.length() + 1 > MAX_KEYWORDS) continue;
            merged.add(kw);
            length += kw.length() + 1;
        }
        return merged;
    }

    private static String sanitizeTitle(String title, String def) {
        String t = StringUtils.defaultIfBlank(title, def)
                .replace('\n', ' ').replace('\r', ' ').trim();
        return StringUtils.abbreviate(t, MAX_TITLE);
    }

    private static String uniqueTitle(String title, Set<String> used) {
        String base = StringUtils.left(StringUtils.defaultString(title), MAX_TITLE);
        String t = base;
        int i = 2;
        while (used.contains(t)) {
            t = StringUtils.left(base, MAX_TITLE - 16) + " (" + i + ")";
            i++;
        }
        return t;
    }

    private static class OutlinePage {
        private final String title;
        private final String summary;
        private final List<Integer> sections;

        private OutlinePage(String title, String summary, List<Integer> sections) {
            this.title = title;
            this.summary = summary;
            this.sections = sections;
        }
    }

    public static class WikiPageDraft {
        private final String title;
        private final String summary;
        private final String content;
        private final List<String> keywords;
        private final List<String> links;
        private final String pageType;
        private int pageIndex;
        private List<Integer> sourcePages = new ArrayList<>();

        private WikiPageDraft(String title, String summary, String content, List<String> keywords,
                              List<String> links, String pageType) {
            this.title = title;
            this.summary = summary;
            this.content = content;
            this.keywords = keywords;
            this.links = links;
            this.pageType = pageType;
        }

        public String getTitle() { return title; }
        public String getSummary() { return summary; }
        public String getContent() { return content; }
        public List<String> getKeywords() { return keywords; }
        public List<String> getLinks() { return links; }
        public String getPageType() { return pageType; }
        public int getPageIndex() { return pageIndex; }
        public void setPageIndex(int pageIndex) { this.pageIndex = pageIndex; }
        public List<Integer> getSourcePages() { return sourcePages; }
        public void setSourcePages(List<Integer> sourcePages) {
            this.sourcePages = sourcePages == null ? new ArrayList<Integer>() : sourcePages;
        }
    }
}
