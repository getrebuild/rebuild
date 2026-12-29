/*!
Copyright (c) REBUILD <https://getrebuild.com/> and/or its owners. All rights reserved.

rebuild is dual-licensed under commercial and open source licenses (GPLv3).
See LICENSE and COMMERCIAL in the project root for license information.
*/

package com.rebuild.core.support.dbindex;

import com.alibaba.druid.DbType;
import com.alibaba.druid.sql.SQLUtils;
import com.alibaba.druid.sql.ast.SQLLimit;
import com.alibaba.druid.sql.ast.SQLExpr;
import com.alibaba.druid.sql.ast.SQLStatement;
import com.alibaba.druid.sql.ast.expr.SQLBetweenExpr;
import com.alibaba.druid.sql.ast.expr.SQLBinaryOpExpr;
import com.alibaba.druid.sql.ast.expr.SQLCharExpr;
import com.alibaba.druid.sql.ast.expr.SQLIdentifierExpr;
import com.alibaba.druid.sql.ast.expr.SQLInListExpr;
import com.alibaba.druid.sql.ast.expr.SQLIntegerExpr;
import com.alibaba.druid.sql.ast.expr.SQLPropertyExpr;
import com.alibaba.druid.sql.ast.expr.SQLVariantRefExpr;
import com.alibaba.druid.sql.ast.statement.SQLDeleteStatement;
import com.alibaba.druid.sql.ast.statement.SQLSelectQueryBlock;
import com.alibaba.druid.sql.ast.statement.SQLSelectStatement;
import com.alibaba.druid.sql.ast.statement.SQLUpdateStatement;
import com.alibaba.druid.sql.dialect.mysql.visitor.MySqlASTVisitorAdapter;
import com.alibaba.druid.sql.visitor.SchemaStatVisitor;
import com.alibaba.druid.stat.TableStat;
import lombok.extern.slf4j.Slf4j;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * SQL 索引建议分析（基于 SQL 结构与现有索引，仅生成建议，不执行 DDL）
 *
 * @author RB
 */
@Slf4j
public class SqlIndexAnalyzer {

    private static final int MAX_INDEX_COLUMNS = 3;
    private static final int MAX_INDEX_NAME_LENGTH = 64;

    public static class TableMeta {
        public final String name;
        private final Map<String, String> columnNames = new LinkedHashMap<>();
        private final Map<String, String> columnTypes = new LinkedHashMap<>();
        private final Map<String, List<String>> indexes = new LinkedHashMap<>();
        private final Set<String> uniqueIndexNames = new LinkedHashSet<>();

        TableMeta(String name) {
            this.name = name;
        }

        void addColumn(String columnName, String dataType) {
            String key = columnName.toLowerCase(Locale.ROOT);
            columnNames.put(key, columnName);
            columnTypes.put(key, dataType == null ? "" : dataType.toLowerCase(Locale.ROOT));
        }

        void addIndexColumn(String indexName, String columnName) {
            addIndexColumn(indexName, columnName, false);
        }

        void addIndexColumn(String indexName, String columnName, boolean unique) {
            List<String> columns = indexes.get(indexName);
            if (columns == null) {
                columns = new ArrayList<>();
                indexes.put(indexName, columns);
            }
            columns.add(columnName);
            if (unique) {
                uniqueIndexNames.add(indexName);
            }
        }

        boolean isUniqueIndex(String indexName) {
            return uniqueIndexNames.contains(indexName);
        }

        public String columnName(String name) {
            if (name == null) return null;
            return columnNames.get(name.toLowerCase(Locale.ROOT));
        }

        public String columnType(String name) {
            if (name == null) return null;
            return columnTypes.get(name.toLowerCase(Locale.ROOT));
        }

        public Map<String, List<String>> getIndexes() {
            return indexes;
        }

        public String getIndexSummary() {
            if (indexes.isEmpty()) return "(none)";
            StringBuilder sb = new StringBuilder();
            int count = 0;
            for (Map.Entry<String, List<String>> e : indexes.entrySet()) {
                if (count >= 8) {
                    sb.append(", ...");
                    break;
                }
                if (count > 0) sb.append(", ");
                sb.append(e.getKey()).append("(").append(String.join(",", e.getValue())).append(")");
                count++;
            }
            return sb.toString();
        }
    }

    public static class SchemaMeta {
        private final Map<String, TableMeta> tables = new LinkedHashMap<>();

        TableMeta addTable(String tableName) {
            String key = tableName.toLowerCase(Locale.ROOT);
            TableMeta meta = tables.get(key);
            if (meta == null) {
                meta = new TableMeta(tableName);
                tables.put(key, meta);
            }
            return meta;
        }

        public TableMeta table(String tableName) {
            String name = normalizeName(tableName);
            if (name == null) return null;
            return tables.get(name.toLowerCase(Locale.ROOT));
        }
    }

    public static class Suggestion {
        public final String table;
        public final List<String> columns;
        public final String ddl;
        public final String reason;
        public final String existingIndexes;
        public String explain;

        Suggestion(String table, List<String> columns, String ddl, String reason, String existingIndexes) {
            this.table = table;
            this.columns = columns;
            this.ddl = ddl;
            this.reason = reason;
            this.existingIndexes = existingIndexes;
        }
    }

    public static SchemaMeta loadSchema(Connection conn) throws SQLException {
        SchemaMeta schema = new SchemaMeta();
        try (Statement stmt = conn.createStatement()) {
            try (ResultSet rs = stmt.executeQuery(
                    "SELECT TABLE_NAME FROM information_schema.TABLES"
                            + " WHERE TABLE_SCHEMA = DATABASE() AND TABLE_TYPE = 'BASE TABLE'")) {
                while (rs.next()) {
                    schema.addTable(rs.getString(1));
                }
            }
            try (ResultSet rs = stmt.executeQuery(
                    "SELECT TABLE_NAME, COLUMN_NAME, DATA_TYPE FROM information_schema.COLUMNS"
                            + " WHERE TABLE_SCHEMA = DATABASE()")) {
                while (rs.next()) {
                    TableMeta meta = schema.table(rs.getString(1));
                    if (meta != null) {
                        meta.addColumn(rs.getString(2), rs.getString(3));
                    }
                }
            }
            try (ResultSet rs = stmt.executeQuery(
                    "SELECT TABLE_NAME, INDEX_NAME, COLUMN_NAME, NON_UNIQUE FROM information_schema.STATISTICS"
                            + " WHERE TABLE_SCHEMA = DATABASE() ORDER BY TABLE_NAME, INDEX_NAME, SEQ_IN_INDEX")) {
                while (rs.next()) {
                    TableMeta meta = schema.table(rs.getString(1));
                    String indexName = rs.getString(2);
                    String columnName = rs.getString(3);
                    boolean unique = rs.getInt(4) == 0;
                    if (meta != null && indexName != null && columnName != null) {
                        meta.addIndexColumn(indexName, columnName, unique);
                    }
                }
            }
        }
        return schema;
    }

    /**
     * @param sql 参数化 SQL（可含 ? 占位符）
     * @param schema 当前库表与索引元数据
     * @return 每张表的索引建议，可能为空
     */
    public static List<Suggestion> analyze(String sql, SchemaMeta schema) {
        List<Suggestion> suggestions = new ArrayList<>();
        SQLStatement statement;
        try {
            statement = SQLUtils.parseSingleStatement(sql, DbType.mysql);
        } catch (Exception ex) {
            // 非 MySQL 语法或 Druid 无法解析的 SQL 直接忽略
            log.debug("Cannot parse sql for index analysis : {}", ex.toString());
            return suggestions;
        }
        if (!(statement instanceof SQLSelectStatement
                || statement instanceof SQLUpdateStatement
                || statement instanceof SQLDeleteStatement)) {
            return suggestions;
        }

        SchemaStatVisitor visitor = new SchemaStatVisitor(DbType.mysql);
        statement.accept(visitor);

        Map<String, TableColumns> perTable = new LinkedHashMap<>();
        for (TableStat.Name name : visitor.getTables().keySet()) {
            TableMeta meta = schema.table(name.getName());
            if (meta != null) {
                perTable.put(meta.name.toLowerCase(Locale.ROOT), new TableColumns(meta));
            }
        }
        if (perTable.isEmpty()) return suggestions;

        for (TableStat.Condition cond : visitor.getConditions()) {
            TableStat.Column column = cond.getColumn();
            if (column == null) continue;
            TableColumns tc = tableColumns(perTable, schema, column.getTable());
            if (tc == null) continue;
            String columnName = normalizeName(column.getName());
            if (columnName == null || tc.meta.columnName(columnName) == null) continue;

            String operator = cond.getOperator();
            operator = operator == null ? "" : operator.trim().toUpperCase(Locale.ROOT);
            if ("=".equals(operator) || "IN".equals(operator)) {
                tc.addEq(columnName);
            } else if (">".equals(operator) || ">=".equals(operator) || "<".equals(operator)
                    || "<=".equals(operator) || "BETWEEN".equals(operator) || "LIKE".equals(operator)) {
                tc.addRange(columnName);
            }
        }
        for (TableStat.Relationship rel : visitor.getRelationships()) {
            addEqColumn(perTable, schema, rel.getLeft());
            addEqColumn(perTable, schema, rel.getRight());
        }
        for (TableStat.Column column : visitor.getOrderByColumns()) {
            addTailColumn(perTable, schema, column);
        }
        for (TableStat.Column column : visitor.getGroupByColumns()) {
            addTailColumn(perTable, schema, column);
        }

        for (TableColumns tc : perTable.values()) {
            Suggestion suggestion = buildSuggestion(tc);
            if (suggestion != null) suggestions.add(suggestion);
        }
        return suggestions;
    }

    /**
     * 尝试构造可执行 EXPLAIN 的具体 SQL（将占位符替换为合成字面量），不可构造时返回 null
     *
     * @param sql 参数化 SQL
     * @param schema 当前库表与索引元数据
     * @return EXPLAIN SQL
     */
    public static String buildExplainSql(String sql, SchemaMeta schema) {
        try {
            String lower = sql.toLowerCase(Locale.ROOT);
            if (lower.contains("union") || countWord(lower, "select") > 1) return null;

            SQLStatement statement = SQLUtils.parseSingleStatement(sql, DbType.mysql);
            if (!(statement instanceof SQLSelectStatement
                    || statement instanceof SQLUpdateStatement
                    || statement instanceof SQLDeleteStatement)) {
                return null;
            }

            SchemaStatVisitor visitor = new SchemaStatVisitor(DbType.mysql);
            statement.accept(visitor);
            TableMeta onlyTable = null;
            for (TableStat.Name name : visitor.getTables().keySet()) {
                TableMeta meta = schema.table(name.getName());
                if (meta == null) return null;
                if (onlyTable != null && !onlyTable.name.equalsIgnoreCase(meta.name)) return null;
                onlyTable = meta;
            }
            if (onlyTable == null) return null;

            statement.accept(new ParameterBinder(onlyTable));

            final int[] remaining = { 0 };
            statement.accept(new MySqlASTVisitorAdapter() {
                @Override
                public boolean visit(SQLVariantRefExpr x) {
                    remaining[0]++;
                    return true;
                }
            });
            if (remaining[0] > 0) return null;

            return "EXPLAIN " + SQLUtils.toSQLString(statement, DbType.mysql);
        } catch (Exception ex) {
            log.debug("Cannot build explain sql : {}", ex.toString());
            return null;
        }
    }

    /**
     * 执行 EXPLAIN 并返回摘要，失败返回 null
     *
     * @param conn
     * @param explainSql {@link #buildExplainSql(String, SchemaMeta)} 的返回值
     * @return
     */
    public static String explain(Connection conn, String explainSql) {
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(explainSql)) {
            ResultSetMetaData md = rs.getMetaData();
            Map<String, Integer> labels = new HashMap<>();
            for (int i = 1; i <= md.getColumnCount(); i++) {
                labels.put(md.getColumnLabel(i).toLowerCase(Locale.ROOT), i);
            }
            Integer iTable = labels.get("table");
            Integer iType = labels.get("type");
            Integer iKey = labels.get("key");
            Integer iRows = labels.get("rows");
            Integer iExtra = labels.get("extra");
            if (iTable == null || iType == null) return null;

            StringBuilder sb = new StringBuilder();
            int count = 0;
            while (rs.next()) {
                String table = rs.getString(iTable);
                if (table == null || table.startsWith("<")) continue;
                if (count >= 5) break;
                if (count > 0) sb.append("; ");
                sb.append("table=").append(table);
                sb.append(", type=").append(rs.getString(iType));
                if (iKey != null) sb.append(", key=").append(String.valueOf(rs.getString(iKey)));
                if (iRows != null) sb.append(", rows=").append(String.valueOf(rs.getString(iRows)));
                if (iExtra != null) {
                    String extra = rs.getString(iExtra);
                    if (extra != null && !extra.isEmpty()) sb.append(", Extra=").append(extra);
                }
                count++;
            }
            return count == 0 ? null : sb.toString();
        } catch (Exception ex) {
            // EXPLAIN 仅用于补充参考信息，失败不影响索引建议输出
            log.debug("Explain sql failed : {}", ex.toString());
            return null;
        }
    }

    // --

    private static Suggestion buildSuggestion(TableColumns tc) {
        List<String> eqCols = new ArrayList<>();
        for (String col : tc.eq) addIndexable(eqCols, tc.meta, col);
        List<String> rangeCols = new ArrayList<>();
        for (String col : tc.range) addIndexable(rangeCols, tc.meta, col);
        List<String> tailCols = new ArrayList<>();
        for (String col : tc.order) addIndexable(tailCols, tc.meta, col);

        List<String> desired = new ArrayList<>();
        desired.addAll(eqCols);
        desired.addAll(rangeCols);
        desired.addAll(tailCols);
        if (desired.isEmpty()) return null;
        if (desired.size() > MAX_INDEX_COLUMNS) {
            desired = new ArrayList<>(desired.subList(0, MAX_INDEX_COLUMNS));
        }
        int eqCount = Math.min(eqCols.size(), desired.size());

        if (isCovered(tc.meta, desired, eqCount)) return null;

        String ddl = buildDdl(tc.meta, desired);
        String reason = "现有索引未覆盖建议列 (" + String.join(", ", desired) + ")";
        return new Suggestion(tc.meta.name, desired, ddl, reason, tc.meta.getIndexSummary());
    }

    private static boolean isCovered(TableMeta meta, List<String> desired, int eqCount) {
        if (desired.isEmpty()) return true;

        Set<String> eqPrefix = new HashSet<>();
        for (int i = 0; i < eqCount; i++) eqPrefix.add(desired.get(i).toLowerCase(Locale.ROOT));

        for (Map.Entry<String, List<String>> e : meta.getIndexes().entrySet()) {
            List<String> indexCols = e.getValue();
            if (meta.isUniqueIndex(e.getKey()) && !indexCols.isEmpty() && indexCols.size() <= eqCount) {
                boolean allEq = true;
                for (String col : indexCols) {
                    if (!eqPrefix.contains(col.toLowerCase(Locale.ROOT))) {
                        allEq = false;
                        break;
                    }
                }
                // 唯一索引列全部等值命中时最多返回 1 行，无需再追加索引列
                if (allEq) return true;
            }
            if (indexCols.size() < eqCount) continue;
            if (eqCount > 0) {
                Set<String> want = new HashSet<>();
                for (int i = 0; i < eqCount; i++) want.add(desired.get(i).toLowerCase(Locale.ROOT));
                Set<String> prefix = new HashSet<>();
                for (int i = 0; i < eqCount; i++) prefix.add(indexCols.get(i).toLowerCase(Locale.ROOT));
                if (!want.equals(prefix)) continue;
            }
            if (indexCols.size() < desired.size()) continue;
            boolean sameSequence = true;
            for (int i = eqCount; i < desired.size(); i++) {
                if (!indexCols.get(i).equalsIgnoreCase(desired.get(i))) {
                    sameSequence = false;
                    break;
                }
            }
            if (sameSequence) return true;
        }
        return false;
    }

    private static String buildDdl(TableMeta meta, List<String> columns) {
        String base = "IX_OPT_" + sanitize(meta.name) + "_" + sanitize(String.join("_", columns));
        base = base.toUpperCase(Locale.ROOT);
        if (base.length() > MAX_INDEX_NAME_LENGTH) base = base.substring(0, MAX_INDEX_NAME_LENGTH);

        Set<String> existingNames = new HashSet<>();
        for (String name : meta.getIndexes().keySet()) {
            existingNames.add(name.toLowerCase(Locale.ROOT));
        }
        String indexName = base;
        int seq = 2;
        while (existingNames.contains(indexName.toLowerCase(Locale.ROOT))) {
            String suffix = "_" + seq++;
            int maxBase = MAX_INDEX_NAME_LENGTH - suffix.length();
            indexName = (base.length() > maxBase ? base.substring(0, maxBase) : base) + suffix;
        }

        StringBuilder ddl = new StringBuilder();
        ddl.append("ALTER TABLE `").append(meta.name).append("` ADD INDEX `").append(indexName).append("` (");
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) ddl.append(", ");
            ddl.append('`').append(columns.get(i)).append('`');
        }
        ddl.append(");");
        return ddl.toString();
    }

    private static boolean isIndexableType(String dataType) {
        if (dataType == null) return false;
        switch (dataType.toLowerCase(Locale.ROOT)) {
            case "text":
            case "tinytext":
            case "mediumtext":
            case "longtext":
            case "blob":
            case "tinyblob":
            case "mediumblob":
            case "longblob":
            case "json":
            case "geometry":
            case "point":
            case "linestring":
            case "polygon":
            case "multipoint":
            case "multilinestring":
            case "multipolygon":
            case "geometrycollection":
                return false;
            default:
                return true;
        }
    }

    private static void addIndexable(List<String> target, TableMeta meta, String column) {
        if (!isIndexableType(meta.columnType(column))) return;
        if (!target.contains(column)) target.add(column);
    }

    private static TableColumns tableColumns(Map<String, TableColumns> perTable, SchemaMeta schema, String tableName) {
        TableMeta meta = schema.table(tableName);
        if (meta == null) return null;
        return perTable.get(meta.name.toLowerCase(Locale.ROOT));
    }

    private static void addEqColumn(Map<String, TableColumns> perTable, SchemaMeta schema, TableStat.Column column) {
        if (column == null) return;
        TableColumns tc = tableColumns(perTable, schema, column.getTable());
        if (tc == null) return;
        String columnName = normalizeName(column.getName());
        if (columnName == null || tc.meta.columnName(columnName) == null) return;
        tc.addEq(columnName);
    }

    private static void addTailColumn(Map<String, TableColumns> perTable, SchemaMeta schema, TableStat.Column column) {
        if (column == null) return;
        TableColumns tc = tableColumns(perTable, schema, column.getTable());
        if (tc == null) return;
        String columnName = normalizeName(column.getName());
        if (columnName == null || tc.meta.columnName(columnName) == null) return;
        tc.addOrder(columnName);
    }

    private static String normalizeName(String name) {
        if (name == null) return null;
        String s = SQLUtils.normalize(name);
        if (s == null) return null;
        int dot = s.lastIndexOf('.');
        if (dot >= 0) s = s.substring(dot + 1);
        return s.isEmpty() ? null : s;
    }

    private static String sanitize(String text) {
        return text.replaceAll("[^A-Za-z0-9_]", "_");
    }

    private static int countWord(String text, String word) {
        String[] parts = text.split("\\b" + word + "\\b");
        return parts.length - 1;
    }

    // --

    private static class TableColumns {
        final TableMeta meta;
        final LinkedHashSet<String> eq = new LinkedHashSet<>();
        final LinkedHashSet<String> range = new LinkedHashSet<>();
        final LinkedHashSet<String> order = new LinkedHashSet<>();

        TableColumns(TableMeta meta) {
            this.meta = meta;
        }

        void addEq(String column) {
            String orig = meta.columnName(column);
            if (orig == null) return;
            range.remove(orig);
            order.remove(orig);
            eq.add(orig);
        }

        void addRange(String column) {
            String orig = meta.columnName(column);
            if (orig == null || eq.contains(orig) || order.contains(orig)) return;
            range.add(orig);
        }

        void addOrder(String column) {
            String orig = meta.columnName(column);
            if (orig == null || eq.contains(orig) || range.contains(orig)) return;
            order.add(orig);
        }
    }

    private static class ParameterBinder extends MySqlASTVisitorAdapter {
        private final TableMeta meta;

        ParameterBinder(TableMeta meta) {
            this.meta = meta;
        }

        private String columnName(SQLExpr expr) {
            String name = null;
            if (expr instanceof SQLIdentifierExpr) {
                name = ((SQLIdentifierExpr) expr).getName();
            } else if (expr instanceof SQLPropertyExpr) {
                name = ((SQLPropertyExpr) expr).getName();
            }
            name = normalizeName(name);
            return name == null || meta.columnName(name) == null ? null : name;
        }

        private SQLExpr literalForColumn(String column) {
            String type = meta.columnType(column);
            if (type == null) return null;
            type = type.toLowerCase(Locale.ROOT);
            switch (type) {
                case "tinyint":
                case "smallint":
                case "mediumint":
                case "int":
                case "integer":
                case "bigint":
                case "decimal":
                case "numeric":
                case "float":
                case "double":
                case "real":
                case "bit":
                    return new SQLIntegerExpr(1);
                case "year":
                    return new SQLIntegerExpr(2020);
                case "date":
                    return new SQLCharExpr("2020-01-01");
                case "datetime":
                case "timestamp":
                    return new SQLCharExpr("2020-01-01 00:00:00");
                case "time":
                    return new SQLCharExpr("00:00:01");
                case "char":
                case "varchar":
                case "binary":
                case "varbinary":
                case "enum":
                case "set":
                    return new SQLCharExpr("x");
                default:
                    return null;
            }
        }

        @Override
        public boolean visit(SQLBinaryOpExpr x) {
            if (x.getRight() instanceof SQLVariantRefExpr) {
                String column = columnName(x.getLeft());
                SQLExpr literal = column == null ? null : literalForColumn(column);
                if (literal != null) x.setRight(literal);
            } else if (x.getLeft() instanceof SQLVariantRefExpr) {
                String column = columnName(x.getRight());
                SQLExpr literal = column == null ? null : literalForColumn(column);
                if (literal != null) x.setLeft(literal);
            }
            return true;
        }

        @Override
        public boolean visit(SQLInListExpr x) {
            String column = columnName(x.getExpr());
            if (column != null) {
                List<SQLExpr> targets = x.getTargetList();
                for (int i = 0; i < targets.size(); i++) {
                    if (targets.get(i) instanceof SQLVariantRefExpr) {
                        SQLExpr literal = literalForColumn(column);
                        if (literal != null) targets.set(i, literal);
                    }
                }
            }
            return true;
        }

        @Override
        public boolean visit(SQLBetweenExpr x) {
            String column = columnName(x.getTestExpr());
            if (column != null) {
                if (x.getBeginExpr() instanceof SQLVariantRefExpr) {
                    SQLExpr literal = literalForColumn(column);
                    if (literal != null) x.setBeginExpr(literal);
                }
                if (x.getEndExpr() instanceof SQLVariantRefExpr) {
                    SQLExpr literal = literalForColumn(column);
                    if (literal != null) x.setEndExpr(literal);
                }
            }
            return true;
        }

        @Override
        public boolean visit(SQLSelectQueryBlock x) {
            SQLLimit limit = x.getLimit();
            if (limit != null) {
                if (limit.getOffset() instanceof SQLVariantRefExpr) limit.setOffset(0);
                if (limit.getRowCount() instanceof SQLVariantRefExpr) limit.setRowCount(20);
            }
            return true;
        }
    }
}
