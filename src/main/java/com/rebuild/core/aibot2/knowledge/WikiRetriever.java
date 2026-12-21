/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.aibot2.knowledge;

import cn.devezhao.commons.CodecUtils;
import cn.devezhao.persist4j.engine.ID;
import com.alibaba.fastjson.JSONObject;
import com.hankcs.hanlp.corpus.synonym.Synonym;
import com.hankcs.hanlp.dictionary.CoreSynonymDictionary;
import com.hankcs.hanlp.dictionary.common.CommonSynonymDictionary;
import com.rebuild.api.user.AuthTokenManager;
import com.rebuild.core.Application;
import com.rebuild.core.support.CommandArgs;
import com.rebuild.core.support.integration.QiniuCloud;
import com.rebuild.utils.AppUtils;
import com.rebuild.utils.CommonsUtils;
import com.rebuild.utils.JSONUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * @author devezhao
 * @since 2026/12/5
 */
@Slf4j
public class WikiRetriever {

    private static final int DEFAULT_TOP_K = 4;
    private static final int MAX_PREVIEW_LENGTH = 3000;
    private static final int MAX_TOTAL_CONTENT = 8000;
    private static final int MIN_QUERY_LENGTH = 2;
    private static final int MAX_KEYWORDS = 8;
    private static final int MAX_ORIGINAL_KEYWORDS = 5;
    private static final int MAX_SYNONYMS_PER_KEYWORD = 2;
    private static final int MAX_FUZZY_VARIANTS = 10;
    // 单次检索的候选页面上限，避免常见关键词把大量正文拉入内存打分
    private static final int MAX_CANDIDATE_ROWS = 300;

    private static final double SYNONYM_SCORE_FACTOR = 0.5;
    private static final double FUZZY_SCORE_FACTOR = 0.3;
    private static final double INDEX_PAGE_WEIGHT = 0.5;

    private static final String SELECT_FIELDS =
            "select wikiPageId,knowledgeId,title,summary,content,keywords,pageType,links,sourcePages";

    public static List<WikiPageResult> retrieve(String query, int topK, Set<ID> scope) {
        if (StringUtils.isBlank(query) || query.trim().length() < MIN_QUERY_LENGTH) {
            return new ArrayList<>();
        }
        if (scope != null && scope.isEmpty()) return new ArrayList<>();
        if (topK <= 0) topK = DEFAULT_TOP_K;

        List<String> keywords = TextChunkStrategy.extractKeywords(query);
        if (keywords.isEmpty()) keywords.add(query.trim());
        if (keywords.size() > MAX_ORIGINAL_KEYWORDS) {
            keywords = keywords.subList(0, MAX_ORIGINAL_KEYWORDS);
        }

        Set<String> originalKeywords = new HashSet<>();
        for (String kw : keywords) originalKeywords.add(kw.toLowerCase());

        List<String> allKeywords = new ArrayList<>(keywords);
        for (String synonym : expandSynonyms(keywords)) {
            if (allKeywords.size() >= MAX_KEYWORDS) break;
            allKeywords.add(synonym);
        }

        Map<ID, WikiPageResult> matched = queryPages(allKeywords, scope, originalKeywords);

        boolean fuzzyFallback = false;
        if (matched.isEmpty()) {
            matched = queryPagesByVariants(keywords, scope);
            fuzzyFallback = !matched.isEmpty();
        }

        attachKnowledgeName(matched);

        List<WikiPageResult> sorted = new ArrayList<>(matched.values());
        sorted.sort(Comparator.comparingDouble(WikiPageResult::getScore).reversed());

        List<WikiPageResult> result = sorted.size() > topK
                ? new ArrayList<>(sorted.subList(0, topK))
                : sorted;
        result = trimByContentLength(result);

        log.info("Wiki retrieve: query='{}', keywords={}, synonyms={}, fuzzyFallback={}, matched={}, returned={}",
                StringUtils.abbreviate(query, 50), keywords.size(),
                allKeywords.size() - keywords.size(), fuzzyFallback, matched.size(), result.size());
        return result;
    }

    public static WikiPageResult readPage(ID pageId, Set<ID> scope) {
        if (pageId == null) return null;
        if (scope != null && scope.isEmpty()) return null;

        String sql = SELECT_FIELDS + " from AibotWikiPage where wikiPageId = ? and knowledgeId in"
                + " (select configId from AibotConfig where isDisabled = 'F' and type = 'KNOWLEDGE'"
                + buildScopeFilter(scope) + ")";
        Object[] row = Application.createQueryNoFilter(sql).setParameter(1, pageId).unique();
        return attachKnowledgeName(toResult(row));
    }

    public static WikiPageResult readPageByTitle(String title, ID knowledgeId, Set<ID> scope) {
        if (StringUtils.isBlank(title)) return null;
        if (scope != null && scope.isEmpty()) return null;

        StringBuilder sql = new StringBuilder(SELECT_FIELDS)
                .append(" from AibotWikiPage where title = ? and knowledgeId in")
                .append(" (select configId from AibotConfig where isDisabled = 'F' and type = 'KNOWLEDGE'")
                .append(buildScopeFilter(scope)).append(")");
        if (knowledgeId != null) sql.append(" and knowledgeId = '").append(knowledgeId.toLiteral()).append("'");
        sql.append(" order by pageType desc, pageIndex");

        Object[][] rows = Application.createQueryNoFilter(sql.toString())
                .setParameter(1, title.trim())
                .array();
        return rows.length == 0 ? null : attachKnowledgeName(toResult(rows[0]));
    }

    private static WikiPageResult attachKnowledgeName(WikiPageResult page) {
        if (page == null) return null;

        Map<ID, WikiPageResult> map = new LinkedHashMap<>();
        map.put(page.getPageId(), page);
        attachKnowledgeName(map);
        return page;
    }

    private static List<String> expandSynonyms(List<String> keywords) {
        List<String> synonyms = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String kw : keywords) seen.add(kw.toLowerCase());

        for (String kw : keywords) {
            try {
                CommonSynonymDictionary.SynonymItem item = CoreSynonymDictionary.get(kw);
                if (item == null || item.synonymList == null) continue;

                int added = 0;
                for (Synonym synonym : item.synonymList) {
                    if (added >= MAX_SYNONYMS_PER_KEYWORD) break;
                    if (synonym.type != Synonym.Type.EQUAL && synonym.type != Synonym.Type.LIKE) continue;
                    String word = synonym.realWord;
                    if (word == null || word.length() < MIN_QUERY_LENGTH) continue;
                    if (!seen.add(word.toLowerCase())) continue;
                    synonyms.add(word);
                    added++;
                }
            } catch (Exception ignored) {
            }
        }
        return synonyms;
    }

    private static Map<ID, WikiPageResult> queryPages(List<String> keywords, Set<ID> scope,
                                                      Set<String> originalKeywords) {
        List<String> validKeywords = new ArrayList<>();
        for (String kw : keywords) {
            if (kw.length() >= MIN_QUERY_LENGTH) validKeywords.add(CommonsUtils.escapeSql(kw));
        }
        if (validKeywords.isEmpty()) return new LinkedHashMap<>();

        StringBuilder where = new StringBuilder("(");
        for (String kw : validKeywords) {
            String like = "'%" + kw + "%'";
            where.append("(title like ").append(like)
                    .append(" or summary like ").append(like)
                    .append(" or keywords like ").append(like)
                    .append(" or content like ").append(like).append(") or ");
        }
        where = new StringBuilder(where.substring(0, where.length() - 4) + ")");

        String baseSql = SELECT_FIELDS + " from AibotWikiPage where knowledgeId in"
                + " (select configId from AibotConfig where isDisabled = 'F' and type = 'KNOWLEDGE'"
                + buildScopeFilter(scope) + ") and ";

        // 配置了全文索引时优先走 MATCH，索引缺失或 SQL 不支持时回退 LIKE
        Object[][] res = null;
        if (CommandArgs.getBoolean(CommandArgs._UseDbFullText)) {
            String fulltext = StringUtils.join(validKeywords, " ");
            try {
                res = Application.createQueryNoFilter(baseSql + "(content match '" + fulltext + "')")
                        .setLimit(MAX_CANDIDATE_ROWS, 0)
                        .array();
            } catch (Exception ex) {
                log.warn("Wiki fulltext search failed, fallback to like : {}", CommonsUtils.getRootMessage(ex));
            }
        }
        if (res == null) {
            res = Application.createQueryNoFilter(baseSql + where)
                    .setLimit(MAX_CANDIDATE_ROWS, 0)
                    .array();
        }

        Map<ID, WikiPageResult> matched = new LinkedHashMap<>();
        for (Object[] row : res) {
            WikiPageResult page = toResult(row);
            if (page == null) continue;
            page.setScore(page.getScore() + scorePage(page, keywords, originalKeywords));
            matched.put(page.getPageId(), page);
        }
        return matched;
    }

    private static Map<ID, WikiPageResult> queryPagesByVariants(List<String> keywords, Set<ID> scope) {
        List<String> variants = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String kw : keywords) {
            if (kw.length() < 2 || !TextChunkStrategy.containsCJK(kw)) continue;
            for (int i = 0; i < kw.length(); i++) {
                String variant = kw.substring(0, i) + kw.substring(i + 1);
                if (variant.isEmpty()) continue;
                if (seen.add(variant.toLowerCase())) variants.add(variant);
            }
        }
        if (variants.isEmpty()) return new LinkedHashMap<>();
        if (variants.size() > MAX_FUZZY_VARIANTS) {
            variants = variants.subList(0, MAX_FUZZY_VARIANTS);
        }

        StringBuilder likes = new StringBuilder("(");
        for (String variant : variants) {
            likes.append("(title like '%").append(CommonsUtils.escapeSql(variant))
                    .append("%' or keywords like '%").append(CommonsUtils.escapeSql(variant))
                    .append("%') or ");
        }
        String where = likes.substring(0, likes.length() - 4) + ")";

        String sql = SELECT_FIELDS + " from AibotWikiPage where knowledgeId in"
                + " (select configId from AibotConfig where isDisabled = 'F' and type = 'KNOWLEDGE'"
                + buildScopeFilter(scope) + ") and " + where;
        Object[][] res = Application.createQueryNoFilter(sql)
                .setLimit(MAX_CANDIDATE_ROWS, 0)
                .array();

        Map<ID, WikiPageResult> matched = new LinkedHashMap<>();
        for (Object[] row : res) {
            WikiPageResult page = toResult(row);
            if (page == null) continue;

            double score = 0;
            String title = StringUtils.lowerCase(StringUtils.defaultString(page.getTitle()));
            String kwField = StringUtils.lowerCase(StringUtils.defaultString(page.getKeywords()));
            for (String variant : variants) {
                String v = variant.toLowerCase();
                if (title.contains(v)) score += 1.5;
                if (kwField.contains(v)) score += 1.0;
            }
            page.setScore(score * FUZZY_SCORE_FACTOR);
            matched.put(page.getPageId(), page);
        }

        log.info("Wiki fuzzy fallback: variants={}, matched={}", variants.size(), matched.size());
        return matched;
    }

    private static double scorePage(WikiPageResult page, List<String> keywords,
                                    Set<String> originalKeywords) {
        double score = 0;
        String title = StringUtils.lowerCase(StringUtils.defaultString(page.getTitle()));
        String summary = StringUtils.lowerCase(StringUtils.defaultString(page.getSummary()));
        String kwField = StringUtils.lowerCase(StringUtils.defaultString(page.getKeywords()));
        String content = StringUtils.lowerCase(StringUtils.defaultString(page.getContent()));

        for (String keyword : keywords) {
            if (keyword.length() < MIN_QUERY_LENGTH) continue;
            String k = keyword.toLowerCase();

            double s = 0;
            if (title.contains(k)) s += 3.0;
            if (kwField.contains(k)) s += 2.0;
            if (summary.contains(k)) s += 1.5;
            if (content.contains(k)) s += 1.0;

            int occurrences = StringUtils.countMatches(content, k);
            if (occurrences > 1) s += Math.min(occurrences * 0.1, 1.0);

            if (!originalKeywords.contains(k)) s *= SYNONYM_SCORE_FACTOR;
            score += s;
        }

        if (WikiCompiler.PAGE_TYPE_INDEX.equals(page.getPageType())) {
            score *= INDEX_PAGE_WEIGHT;
        }
        return score;
    }

    private static WikiPageResult toResult(Object[] row) {
        if (row == null) return null;

        WikiPageResult page = new WikiPageResult();
        page.setPageId((ID) row[0]);
        page.setKnowledgeId((ID) row[1]);
        page.setTitle((String) row[2]);
        page.setSummary((String) row[3]);
        page.setContent((String) row[4]);
        page.setKeywords((String) row[5]);
        page.setPageType((String) row[6]);
        page.setLinks((String) row[7]);
        page.setSourcePages((String) row[8]);
        page.setScore(0);
        return page;
    }

    private static void attachKnowledgeName(Map<ID, WikiPageResult> pages) {
        if (pages.isEmpty()) return;

        List<ID> knowledgeIds = new ArrayList<>();
        for (WikiPageResult page : pages.values()) {
            if (page.getKnowledgeId() != null && !knowledgeIds.contains(page.getKnowledgeId())) {
                knowledgeIds.add(page.getKnowledgeId());
            }
        }
        if (knowledgeIds.isEmpty()) return;

        StringBuilder sql = new StringBuilder(
                "select configId,name,config from AibotConfig where type = 'KNOWLEDGE' and configId in (");
        for (int i = 0; i < knowledgeIds.size(); i++) {
            if (i > 0) sql.append(",");
            sql.append("'").append(knowledgeIds.get(i)).append("'");
        }
        sql.append(")");

        Map<ID, String> nameMap = new HashMap<>();
        Map<ID, String> linkMap = new HashMap<>();
        Map<ID, String> fileMap = new HashMap<>();
        for (Object[] row : Application.createQueryNoFilter(sql.toString()).array()) {
            ID id = (ID) row[0];
            nameMap.put(id, (String) row[1]);
            String fileKey = sourceFileKey((String) row[2]);
            if (fileKey != null) fileMap.put(id, QiniuCloud.parseFileName(fileKey));
            linkMap.put(id, buildSourceLink(fileKey));
        }

        for (WikiPageResult page : pages.values()) {
            if (page.getKnowledgeId() != null) {
                page.setKnowledgeName(nameMap.get(page.getKnowledgeId()));
                page.setSourceLink(linkMap.get(page.getKnowledgeId()));
                page.setSourceFile(fileMap.get(page.getKnowledgeId()));
            }
        }
    }

    private static String sourceFileKey(String configJson) {
        JSONObject conf = (JSONObject) JSONUtils.parseSafe(configJson);
        if (conf == null || !KnowledgeBuilder.SOURCE_FILE.equals(conf.getString("sourceType"))) {
            return null;
        }

        JSONObject sourceConfig = (JSONObject) JSONUtils.parseSafe(conf.getString("sourceConfig"));
        return sourceConfig != null ? StringUtils.trimToNull(sourceConfig.getString("file")) : null;
    }

    private static String buildSourceLink(String fileKey) {
        if (StringUtils.isBlank(fileKey)) return null;

        String fileUrl = String.format("/filex/download/%s?_csrfToken=%s&attname=%s",
                CodecUtils.urlEncode(fileKey).replace("%2F", "/"),
                AuthTokenManager.generateCsrfToken(90),
                CodecUtils.urlEncode(QiniuCloud.parseFileName(fileKey)));
        fileUrl = AppUtils.getContextPath(fileUrl);
        return fileUrl;
    }

    private static List<WikiPageResult> trimByContentLength(List<WikiPageResult> pages) {
        List<WikiPageResult> result = new ArrayList<>();
        int totalLen = 0;
        for (WikiPageResult page : pages) {
            String content = page.getContent();
            int contentLen = content != null ? content.length() : 0;
            if (contentLen > MAX_PREVIEW_LENGTH) {
                content = content.substring(0, MAX_PREVIEW_LENGTH) + "...";
                page.setContent(content);
                contentLen = content.length();
            }

            if (totalLen + contentLen > MAX_TOTAL_CONTENT) break;
            totalLen += contentLen;
            result.add(page);
        }
        return result;
    }

    private static String buildScopeFilter(Set<ID> scope) {
        if (scope == null) return "";
        List<String> ids = new ArrayList<>();
        for (ID id : scope) ids.add("'" + id.toLiteral() + "'");
        return " and configId in (" + StringUtils.join(ids, ",") + ")";
    }

}
