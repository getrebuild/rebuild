/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.support.dbindex;

import com.alibaba.druid.stat.DruidStatManagerFacade;
import com.rebuild.core.Application;
import com.rebuild.core.support.setup.Installer;
import lombok.extern.slf4j.Slf4j;

import javax.sql.DataSource;
import java.sql.Connection;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 基于 Druid SQL 统计的慢 SQL 诊断与索引建议（仅输出日志，不执行 DDL）
 *
 * @author RB
 */
@Slf4j
public class DbIndexAdvisor {

    private static final long MIN_TOTAL_MS = 1000L;
    private static final long MIN_AVG_MS = 100L;
    private static final int MAX_CANDIDATES = 20;
    private static final int MAX_SQL_LENGTH = 4000;
    private static final int MAX_SQL_LOG_LENGTH = 800;
    private static final int MAX_EXPLAINS = 10;
    private static final AtomicBoolean H2_SKIPPED = new AtomicBoolean(false);

    private static final class Candidate {
        final String sql;
        final long executeCount;
        final long totalTime;
        final long maxTime;
        final long errorCount;

        Candidate(String sql, long executeCount, long totalTime, long maxTime, long errorCount) {
            this.sql = sql;
            this.executeCount = executeCount;
            this.totalTime = totalTime;
            this.maxTime = maxTime;
            this.errorCount = errorCount;
        }
    }

    private static final class SuggestionRecord {
        final Candidate candidate;
        final SqlIndexAnalyzer.Suggestion suggestion;

        SuggestionRecord(Candidate candidate, SqlIndexAnalyzer.Suggestion suggestion) {
            this.candidate = candidate;
            this.suggestion = suggestion;
        }
    }

    public void run() {
        if (Installer.isUseH2()) {
            if (H2_SKIPPED.compareAndSet(false, true)) {
                log.warn("DbIndexAdvisor only supports MySQL, skipped in H2 quick-install mode");
            }
            return;
        }
        try {
            doRun();
        } catch (Exception ex) {
            log.error("DbIndexAdvisor run failed", ex);
        }
    }

    private void doRun() {
        List<Map<String, Object>> stats = DruidStatManagerFacade.getInstance().getSqlStatDataList(null);
        List<Candidate> candidates = new ArrayList<>();
        int totalSqls = 0;
        if (stats != null) {
            for (Map<String, Object> stat : stats) {
                if (stat == null) continue;
                Object sqlObj = stat.get("SQL");
                if (!(sqlObj instanceof String)) continue;
                String sql = ((String) sqlObj).trim();
                if (sql.isEmpty()) continue;
                totalSqls++;

                long executeCount = longValue(stat.get("ExecuteCount"));
                long totalTime = longValue(stat.get("TotalTime"));
                if (executeCount <= 0) continue;
                if (totalTime < MIN_TOTAL_MS && totalTime < executeCount * MIN_AVG_MS) continue;
                if (sql.length() > MAX_SQL_LENGTH) continue;

                String lower = sql.toLowerCase(Locale.ROOT);
                if (lower.startsWith("explain ") || lower.contains("information_schema")) continue;
                candidates.add(new Candidate(sql, executeCount, totalTime,
                        longValue(stat.get("MaxTimespan")), longValue(stat.get("ErrorCount"))));
            }
        }
        if (totalSqls == 0) {
            log.info("Druid SQL stats empty, skipped (check Druid mergeStat filter enabled)");
            return;
        }

        candidates.sort((a, b) -> {
            int cmp = Long.compare(b.totalTime, a.totalTime);
            return cmp != 0 ? cmp : Long.compare(b.executeCount, a.executeCount);
        });
        if (candidates.size() > MAX_CANDIDATES) {
            candidates = new ArrayList<>(candidates.subList(0, MAX_CANDIDATES));
        }

        StringBuilder report = new StringBuilder();
        report.append("\n================ DB INDEX ADVISOR ================\n");
        report.append("time: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()));
        report.append(" | druid sqls: ").append(totalSqls);
        report.append(" | candidates: ").append(candidates.size()).append("\n");
        if (candidates.isEmpty()) {
            report.append("no sql over threshold.");
            log.info(report.toString());
            return;
        }

        int explainBudget = MAX_EXPLAINS;
        int suggestionCount = 0;
        int seq = 0;
        boolean analysisFailed = false;
        try (Connection conn = Application.getBean(DataSource.class).getConnection()) {
            SqlIndexAnalyzer.SchemaMeta schema = SqlIndexAnalyzer.loadSchema(conn);

            List<SuggestionRecord> records = new ArrayList<>();
            Set<String> seenDdl = new HashSet<>();
            for (Candidate candidate : candidates) {
                List<SqlIndexAnalyzer.Suggestion> suggestions = SqlIndexAnalyzer.analyze(candidate.sql, schema);
                for (SqlIndexAnalyzer.Suggestion suggestion : suggestions) {
                    if (seenDdl.add(suggestion.ddl)) {
                        records.add(new SuggestionRecord(candidate, suggestion));
                    }
                }
            }
            List<SuggestionRecord> kept = filterCoveredSuggestions(records);

            Map<Candidate, String> explainByCandidate = new HashMap<>();
            for (SuggestionRecord record : kept) {
                Candidate candidate = record.candidate;
                SqlIndexAnalyzer.Suggestion suggestion = record.suggestion;
                if (!explainByCandidate.containsKey(candidate)) {
                    String explainSummary = null;
                    if (explainBudget > 0) {
                        String explainSql = SqlIndexAnalyzer.buildExplainSql(candidate.sql, schema);
                        if (explainSql != null) {
                            explainBudget--;
                            explainSummary = SqlIndexAnalyzer.explain(conn, explainSql);
                        }
                    }
                    explainByCandidate.put(candidate, explainSummary);
                }
                suggestion.explain = explainByCandidate.get(candidate);
                seq++;
                suggestionCount++;
                report.append("\n[").append(seq).append("] table=").append(suggestion.table);
                report.append(" | executions=").append(candidate.executeCount);
                report.append(" | avg=").append(avgMs(candidate.totalTime, candidate.executeCount)).append("ms");
                report.append(" | max=").append(candidate.maxTime).append("ms");
                report.append(" | total=").append(candidate.totalTime).append("ms");
                report.append(" | errors=").append(candidate.errorCount).append("\n");
                report.append("    sql: ").append(oneLine(candidate.sql, MAX_SQL_LOG_LENGTH)).append("\n");
                report.append("    existing indexes: ").append(suggestion.existingIndexes).append("\n");
                if (suggestion.explain != null) {
                    report.append("    explain: ").append(suggestion.explain).append("\n");
                }
                report.append("    reason: ").append(suggestion.reason).append("\n");
                report.append("    suggestion (NOT executed): ").append(suggestion.ddl).append("\n");
            }
        } catch (Exception ex) {
            analysisFailed = true;
            log.error("DB index analysis failed", ex);
        }

        if (analysisFailed) {
            report.append("\nanalysis failed, see error log.");
        } else if (suggestionCount == 0) {
            report.append("\nno index suggestion.");
        } else {
            report.append("\n[仅生成索引建议，未执行任何 DDL]");
        }
        log.info(report.toString());
    }

    private static List<SuggestionRecord> filterCoveredSuggestions(List<SuggestionRecord> records) {
        List<SuggestionRecord> kept = new ArrayList<>();
        for (SuggestionRecord record : records) {
            if (coveredByOtherSuggestion(record, records)) continue;
            kept.add(record);
        }
        return kept;
    }

    private static boolean coveredByOtherSuggestion(SuggestionRecord record, List<SuggestionRecord> records) {
        List<String> columns = record.suggestion.columns;
        for (SuggestionRecord other : records) {
            if (other == record) continue;
            if (!other.suggestion.table.equalsIgnoreCase(record.suggestion.table)) continue;
            List<String> otherColumns = other.suggestion.columns;
            if (otherColumns.size() <= columns.size()) continue;
            if (isPrefix(columns, otherColumns)) return true;
        }
        return false;
    }

    private static boolean isPrefix(List<String> prefix, List<String> all) {
        if (all.size() < prefix.size()) return false;
        for (int i = 0; i < prefix.size(); i++) {
            if (!all.get(i).equalsIgnoreCase(prefix.get(i))) return false;
        }
        return true;
    }

    private static long longValue(Object value) {
        if (value instanceof Number) return ((Number) value).longValue();
        return 0L;
    }

    private static String oneLine(String text, int maxLength) {
        String s = text.replaceAll("\\s+", " ").trim();
        if (s.length() > maxLength) s = s.substring(0, maxLength) + "...";
        return s;
    }

    private static String avgMs(long total, long count) {
        if (count <= 0) return "0";
        return new DecimalFormat("0.#").format((double) total / count);
    }
}
