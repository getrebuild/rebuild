/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.knowledge;

import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.rebuild.core.Application;
import com.rebuild.core.aibot2.service.AibotConfigManager;
import com.rebuild.core.aibot2.vector.FileData;
import com.rebuild.core.aibot2.vector.ListData;
import com.rebuild.core.aibot2.vector.RecordData;
import com.rebuild.core.metadata.EntityHelper;
import com.rebuild.core.privileges.UserService;
import com.rebuild.core.service.TransactionManual;
import com.rebuild.core.service.query.QueryHelper;
import com.rebuild.core.support.RebuildConfiguration;
import com.rebuild.core.support.general.RecordBuilder;
import com.rebuild.core.support.integration.QiniuCloud;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.JSONUtils;
import com.rebuild.utils.OkHttpUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.jsoup.Jsoup;
import org.springframework.transaction.TransactionStatus;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 知识库构建服务
 *
 * @author devezhao
 * @since 2026/8/5
 */
@Slf4j
public class KnowledgeBuilder {

    public static final String SOURCE_FILE = "FILE";
    public static final String SOURCE_RECORD = "RECORD";
    public static final String SOURCE_LIST = "LIST";
    public static final String SOURCE_URL = "URL";
    public static final String SOURCE_TEXT = "TEXT";

    public static final String WIKI_NONE = "NONE";
    public static final String WIKI_BUILDING = "BUILDING";
    public static final String WIKI_READY = "READY";
    public static final String WIKI_FAILED = "FAILED";

    public static final String IMAGES_ROOT = "rb/AIBOT_KBS/";

    // 专用串行构建队列。单线程保证同一知识库不会并发构建（避免页面删插竞态），
    // 且不占用全局 TaskExecutors 单线程队列，避免长耗时构建阻塞系统日志等任务
    private static final ExecutorService BUILD_EXEC = new ThreadPoolExecutor(
            1, 1, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>());

    // 已排队待执行的构建任务（同一知识库只允许排队一个）
    private static final Set<ID> PENDING_BUILDS = ConcurrentHashMap.newKeySet();

    /**
     * 是否有排队中的构建任务。
     * 排队任务开始执行时会重读最新配置，因此排队期间无需重复提交
     *
     * @param knowledgeId
     * @return
     */
    public static boolean isBuildPending(ID knowledgeId) {
        return PENDING_BUILDS.contains(knowledgeId);
    }

    /**
     * 异步（排队）构建知识库。配置在执行时重读，确保提交后、执行前的编辑能生效
     *
     * @param knowledgeId
     */
    public static void buildAsync(ID knowledgeId) {
        PENDING_BUILDS.add(knowledgeId);
        BUILD_EXEC.execute(() -> {
            PENDING_BUILDS.remove(knowledgeId);
            try {
                Object[] knowledge = Application.createQueryNoFilter(
                        "select name,config from AibotConfig where configId = ? and type = 'KNOWLEDGE'")
                        .setParameter(1, knowledgeId)
                        .unique();
                // 知识库可能已被删除
                if (knowledge == null) return;

                String name = (String) knowledge[0];
                JSONObject conf = (JSONObject) JSONUtils.parseSafe((String) knowledge[1]);
                String sourceType = conf != null ? conf.getString("sourceType") : null;
                String sourceConfig = conf != null ? conf.getString("sourceConfig") : null;

                // 再次置为编译中，避免被前一个任务的完成状态覆盖
                updateWikiStatus(knowledgeId, WIKI_BUILDING, null);
                build(knowledgeId, sourceType, sourceConfig, name);
            } catch (Exception ex) {
                updateWikiStatus(knowledgeId, WIKI_FAILED, null);
                log.error("Failed to compile knowledge wiki: {}", knowledgeId, ex);
            }
        });
    }

    /**
     * 编译（或重新编译）知识库的 Wiki 页面
     *
     * @param knowledgeId
     * @param sourceType
     * @param sourceConfig
     * @param knowledgeName
     */
    private static void build(ID knowledgeId, String sourceType, String sourceConfig, String knowledgeName) {
        deleteImages(knowledgeId);
        String content = extractContent(sourceType, sourceConfig, knowledgeName, getImagesDir(knowledgeId));
        if (StringUtils.isBlank(content)) {
            throw new IllegalStateException("未提取到内容");
        }
        if (content.length() > WikiCompiler.MAX_SOURCE_LENGTH) {
            log.warn("Knowledge content too long ({}), truncated to {} : {}",
                    content.length(), WikiCompiler.MAX_SOURCE_LENGTH, knowledgeName);
            content = truncateSource(content);
        }

        List<WikiCompiler.WikiPageDraft> pages = WikiCompiler.compile(knowledgeName, sourceType, content);
        if (pages.isEmpty()) {
            throw new IllegalStateException("未编译出 Wiki 页面");
        }

        int contentCount = 0;
        for (WikiCompiler.WikiPageDraft page : pages) {
            if (!WikiCompiler.PAGE_TYPE_INDEX.equals(page.getPageType())) contentCount++;
        }

        TransactionStatus tx = TransactionManual.newTransaction();
        try {
            if (!knowledgeExists(knowledgeId)) {
                throw new IllegalStateException("知识库已被删除");
            }

            Object[][] oldPages = Application.createQueryNoFilter(
                    "select wikiPageId from AibotWikiPage where knowledgeId = ?")
                    .setParameter(1, knowledgeId)
                    .array();
            for (Object[] row : oldPages) {
                Application.getCommonsService().delete((ID) row[0]);
            }

            for (WikiCompiler.WikiPageDraft page : pages) {
                RecordBuilder.builder(EntityHelper.AibotWikiPage)
                        .add("knowledgeId", knowledgeId)
                        .add("title", page.getTitle())
                        .add("summary", CommonsUtils.maxstr(page.getSummary(), 500))
                        .add("content", page.getContent())
                        .add("keywords", CommonsUtils.maxstr(
                                StringUtils.join(page.getKeywords(), ","), 1000))
                        .add("pageType", page.getPageType())
                        .add("pageIndex", page.getPageIndex())
                        .add("links", CommonsUtils.maxstr(JSON.toJSONString(page.getLinks()), 1000))
                        .save(UserService.SYSTEM_USER);
            }

            if (!knowledgeExists(knowledgeId)) {
                throw new IllegalStateException("知识库已被删除");
            }
            TransactionManual.commit(tx);
        } catch (Exception ex) {
            TransactionManual.rollback(tx);
            throw ex;
        }

        updateWikiStatus(knowledgeId, WIKI_READY, contentCount);
        log.info("Knowledge wiki compiled: name={}, pages={}, contents={}",
                knowledgeName, pages.size(), contentCount);
    }

    /**
     * 按节/行边界截断资料，避免切在表格中间或丢掉半个 sheet。
     *
     * @param content
     * @return
     */
    private static String truncateSource(String content) {
        int max = WikiCompiler.MAX_SOURCE_LENGTH;
        String marker = "\n\n...（内容超出上限，已截断，原始长度 " + content.length() + " 字符）";
        int limit = Math.max(1, max - marker.length());
        int end = content.lastIndexOf("\n## ", limit);
        if (end < limit / 2) end = content.lastIndexOf('\n', limit);
        if (end < limit / 2) end = limit;
        return content.substring(0, end).trim() + marker;
    }

    /**
     * 根据来源类型提取原始内容
     *
     * @param sourceType
     * @param sourceConfig
     * @param knowledgeName
     * @param imagesDir
     * @return
     */
    private static String extractContent(String sourceType, String sourceConfig, String knowledgeName, File imagesDir) {
        if (StringUtils.isBlank(sourceConfig)) {
            log.warn("Empty sourceConfig for knowledge: {}", knowledgeName);
            return null;
        }

        JSONObject config = JSONObject.parseObject(sourceConfig);

        switch (sourceType) {
            case SOURCE_FILE: {
                String filePath = config.getString("file");
                if (StringUtils.isBlank(filePath)) return null;
                try {
                    return new FileData(filePath, imagesDir).toVector();
                } catch (Exception e) {
                    log.error("Failed to extract file content: {}", filePath, e);
                    return null;
                }
            }
            case SOURCE_RECORD: {
                String recordId = config.getString("record");
                if (!ID.isId(recordId)) return null;
                try {
                    return new RecordData(ID.valueOf(recordId)).toVector();
                } catch (Exception e) {
                    log.error("Failed to extract record content: {}", recordId, e);
                    return null;
                }
            }
            case SOURCE_LIST: {
                JSONObject listFilter = config.getJSONObject("listFilter");
                if (listFilter == null) return null;
                try {
                    return new ListData(listFilter).toVector();
                } catch (Exception e) {
                    log.error("Failed to extract list content", e);
                    return null;
                }
            }
            case SOURCE_URL: {
                String url = config.getString("url");
                if (StringUtils.isBlank(url)) return null;
                CommonsUtils.checkUrlSafe(url);
                try {
                    String html = OkHttpUtils.get(url);
                    return Jsoup.parse(html).text();
                } catch (Exception e) {
                    log.error("Failed to fetch URL: {}", url, e);
                    return null;
                }
            }
            case SOURCE_TEXT: {
                return config.getString("text");
            }
            default:
                log.warn("Unknown source type: {}", sourceType);
                return null;
        }
    }

    /**
     * 选择分片策略。有标题时优先按标题切，避免文档中的单张表格导致全文按行切开。
     *
     * @param sourceType
     * @param content
     * @return
     */
    static ChunkStrategy chooseStrategy(String sourceType, String content) {
        switch (sourceType) {
            case SOURCE_RECORD:
            case SOURCE_LIST:
                return new TableChunkStrategy();
            case SOURCE_TEXT:
            case SOURCE_URL:
                return isMarkdownContent(content) ? new MarkdownChunkStrategy() : new TextChunkStrategy();
            case SOURCE_FILE:
                if (isMarkdownContent(content)) return new MarkdownChunkStrategy();
                if (isTableContent(content)) return new TableChunkStrategy();
                return new TextChunkStrategy();
            default:
                return new TextChunkStrategy();
        }
    }

    private static boolean isMarkdownContent(String content) {
        for (String mark : new String[]{"## ", "### ", "#### "}) {
            if (content.startsWith(mark) || content.contains("\n" + mark)) return true;
        }
        return false;
    }

    private static boolean isTableContent(String content) {
        String text = content.trim();
        return text.startsWith("|")
                && (text.contains("|---") || text.contains("| ---"));
    }

    /**
     * 知识库图片目录。
     *
     * @param knowledgeId
     * @return
     */
    private static File getImagesDir(ID knowledgeId) {
        return RebuildConfiguration.getFileOfData(IMAGES_ROOT + knowledgeId);
    }

    /**
     * 删除知识库图片目录（重建前或知识库删除时）。
     *
     * @param knowledgeId
     */
    public static void deleteImages(ID knowledgeId) {
        File dir = getImagesDir(knowledgeId);
        if (dir.exists() && !FileUtils.deleteQuietly(dir)) {
            log.warn("Failed to delete knowledge images directory : {}", dir);
        }
    }

    /**
     * 按图片序号取前 N 张。
     *
     * @param knowledgeId
     * @param limit
     * @return
     */
    public static List<File> findImages(ID knowledgeId, int limit) {
        List<File> images = new ArrayList<>();
        File dir = getImagesDir(knowledgeId);
        File[] files = dir.isDirectory() ? dir.listFiles(File::isFile) : null;
        if (files == null || files.length == 0 || limit <= 0) return images;

        Arrays.sort(files, Comparator.comparingInt(KnowledgeBuilder::imageIndexOf));
        for (File file : files) {
            if (imageIndexOf(file) <= 0) continue;
            images.add(file);
            if (images.size() >= limit) break;
        }
        return images;
    }

    private static int imageIndexOf(File file) {
        String name = file.getName();
        int split = name.indexOf('_');
        if (split < 0) split = name.indexOf('.');
        if (split <= 0) return 0;
        try {
            return Integer.parseInt(name.substring(0, split));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * 删除知识库的源文件（仅文件型知识库）。
     *
     * @param configJson
     */
    public static void deleteSourceFile(String configJson) {
        try {
            Object parsed = JSONUtils.parseSafe(configJson);
            if (!(parsed instanceof JSONObject)) return;
            JSONObject config = (JSONObject) parsed;
            if (!SOURCE_FILE.equals(config.getString("sourceType"))) return;

            Object sourceParsed = JSONUtils.parseSafe(config.getString("sourceConfig"));
            if (!(sourceParsed instanceof JSONObject)) return;
            String fileKey = ((JSONObject) sourceParsed).getString("file");
            if (StringUtils.isBlank(fileKey)) return;

            QiniuCloud.deleteFiles(fileKey);
        } catch (Exception e) {
            log.warn("Failed to delete knowledge source file", e);
        }
    }

    private static boolean knowledgeExists(ID knowledgeId) {
        Object type = QueryHelper.queryFieldValue(knowledgeId, "type");
        return AibotConfigManager.TYPE_KNOWLEDGE.equals(String.valueOf(type));
    }

    /**
     * 更新知识库的 Wiki 编译状态
     *
     * @param knowledgeId
     * @param status NONE/BUILDING/READY/FAILED
     * @param pageCount 内容数，null 表示不更新
     */
    public static void updateWikiStatus(ID knowledgeId, String status, Integer pageCount) {
        Object[] o = Application.createQueryNoFilter(
                "select config from AibotConfig where configId = ? and type = 'KNOWLEDGE'")
                .setParameter(1, knowledgeId)
                .unique();
        if (o == null) return;

        JSONObject config = (o[0] != null)
                ? (JSONObject) JSONUtils.parseSafe((String) o[0]) : new JSONObject();
        if (config == null) config = new JSONObject();

        config.put("wikiStatus", status);
        if (pageCount != null) config.put("pageCount", pageCount);

        RecordBuilder.builder(knowledgeId)
                .add("config", config.toJSONString())
                .save(UserService.SYSTEM_USER);
    }
}
