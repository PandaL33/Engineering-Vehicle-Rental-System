package hk.evr.common.scope;

import java.util.ArrayList;
import java.util.List;

/**
 * SQL 谓词注入器：把 scope 片段安全地插进 WHERE（方案 §5.3 NC-08/NC-09）。
 *
 * <p>不修改原 {@link org.apache.ibatis.mapping.MappedStatement}，只产出新 SQL 文本与
 * 「插入点之前的 ? 数量」，供 {@link ScopeSqlSource} 同步调整参数映射顺序。
 *
 * <p>扫描是"词法级"的：单引号字符串、双引号标识符、行注释、块注释、美元引号都跳过，
 * 只在括号深度 0 处识别子句关键字，避免把 {@code 'WHERE'} 字面量或子查询里的 WHERE 误判。
 */
public final class SqlRewriter {

    private SqlRewriter() {
    }

    public static final class Rewrite {
        private final String sql;
        private final int parameterIndex;

        Rewrite(String sql, int parameterIndex) {
            this.sql = sql;
            this.parameterIndex = parameterIndex;
        }

        public String sql() {
            return sql;
        }

        /** 新谓词里的第 1 个 {@code ?} 在最终 SQL 中对应的参数下标。 */
        public int parameterIndex() {
            return parameterIndex;
        }
    }

    /**
     * 在 SQL 的 WHERE 子句末尾追加 {@code AND (predicate)}；无 WHERE 则补 {@code WHERE (predicate)}。
     *
     * <p>插入点位于顶层 ORDER BY / GROUP BY / LIMIT / OFFSET / RETURNING / FOR UPDATE / UNION 之前，
     * 因此不会破坏分页、排序与 RETURNING。
     */
    public static Rewrite appendPredicate(String originalSql, String predicate) {
        String sql = stripTrailingSemicolon(originalSql);
        List<Token> tokens = tokenize(sql);
        int suffixStart = suffixStart(tokens, sql.length());
        boolean hasWhere = hasTopLevelWhere(tokens, suffixStart);

        String head = sql.substring(0, suffixStart).stripTrailing();
        String suffix = sql.substring(suffixStart);
        StringBuilder sb = new StringBuilder(head.length() + predicate.length() + suffix.length() + 24);
        sb.append(head);
        if (hasWhere) {
            sb.append(" AND (").append(predicate).append(")");
        } else {
            sb.append(" WHERE (").append(predicate).append(")");
        }
        if (!suffix.isEmpty()) {
            sb.append(' ').append(suffix);
        } else {
            sb.append(' ');
        }
        return new Rewrite(sb.toString(), countPlaceholders(sql, suffixStart));
    }

    private static String stripTrailingSemicolon(String sql) {
        String s = sql == null ? "" : sql;
        int end = s.length();
        while (end > 0 && Character.isWhitespace(s.charAt(end - 1))) {
            end--;
        }
        if (end > 0 && s.charAt(end - 1) == ';') {
            end--;
            while (end > 0 && Character.isWhitespace(s.charAt(end - 1))) {
                end--;
            }
        }
        return s.substring(0, end);
    }

    private static int suffixStart(List<Token> tokens, int fallback) {
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.depth != 0) {
                continue;
            }
            if (isSuffixKeyword(tokens, i)) {
                return t.start;
            }
        }
        return fallback;
    }

    private static boolean isSuffixKeyword(List<Token> tokens, int i) {
        Token t = tokens.get(i);
        switch (t.text) {
            case "ORDER":
            case "GROUP":
                return next(tokens, i, "BY");
            case "ON":
                return next(tokens, i, "CONFLICT");
            case "FOR":
                return next(tokens, i, "UPDATE") || next(tokens, i, "SHARE") || next(tokens, i, "NO");
            case "HAVING":
            case "LIMIT":
            case "OFFSET":
            case "RETURNING":
            case "UNION":
            case "EXCEPT":
            case "INTERSECT":
                return true;
            default:
                return false;
        }
    }

    private static boolean next(List<Token> tokens, int i, String text) {
        return i + 1 < tokens.size() && text.equals(tokens.get(i + 1).text);
    }

    private static boolean hasTopLevelWhere(List<Token> tokens, int before) {
        for (Token t : tokens) {
            if (t.depth == 0 && "WHERE".equals(t.text) && t.start < before) {
                return true;
            }
        }
        return false;
    }

    private static int countPlaceholders(String sql, int endExclusive) {
        int count = 0;
        int i = 0;
        int n = Math.min(endExclusive, sql.length());
        while (i < n) {
            char c = sql.charAt(i);
            if (c == '\'') {
                i = skipSingleQuoted(sql, i, n);
            } else if (c == '"') {
                i = skipDoubleQuoted(sql, i, n);
            } else if (c == '-' && i + 1 < n && sql.charAt(i + 1) == '-') {
                i = skipLineComment(sql, i, n);
            } else if (c == '/' && i + 1 < n && sql.charAt(i + 1) == '*') {
                i = skipBlockComment(sql, i, n);
            } else if (c == '$' && dollarTagEnd(sql, i, n) > 0) {
                int tagEnd = dollarTagEnd(sql, i, n);
                i = skipDollarQuoted(sql, tagEnd, n);
            } else {
                if (c == '?') {
                    count++;
                }
                i++;
            }
        }
        return count;
    }

    private static List<Token> tokenize(String sql) {
        List<Token> tokens = new ArrayList<>();
        int depth = 0;
        int i = 0;
        int n = sql.length();
        while (i < n) {
            char c = sql.charAt(i);
            if (c == '\'') {
                i = skipSingleQuoted(sql, i, n);
            } else if (c == '"') {
                i = skipDoubleQuoted(sql, i, n);
            } else if (c == '-' && i + 1 < n && sql.charAt(i + 1) == '-') {
                i = skipLineComment(sql, i, n);
            } else if (c == '/' && i + 1 < n && sql.charAt(i + 1) == '*') {
                i = skipBlockComment(sql, i, n);
            } else if (c == '$' && dollarTagEnd(sql, i, n) > 0) {
                i = skipDollarQuoted(sql, dollarTagEnd(sql, i, n), n);
            } else if (c == '(') {
                depth++;
                i++;
            } else if (c == ')') {
                depth = Math.max(0, depth - 1);
                i++;
            } else if (Character.isLetter(c) || c == '_') {
                int start = i;
                while (i < n && (Character.isLetterOrDigit(sql.charAt(i)) || sql.charAt(i) == '_')) {
                    i++;
                }
                tokens.add(new Token(sql.substring(start, i).toUpperCase(), start, depth));
            } else {
                i++;
            }
        }
        return tokens;
    }

    private static int skipSingleQuoted(String sql, int i, int n) {
        int j = i + 1;
        while (j < n) {
            if (sql.charAt(j) == '\'') {
                if (j + 1 < n && sql.charAt(j + 1) == '\'') {
                    j += 2;
                    continue;
                }
                return j + 1;
            }
            j++;
        }
        return n;
    }

    private static int skipDoubleQuoted(String sql, int i, int n) {
        int j = i + 1;
        while (j < n) {
            if (sql.charAt(j) == '"') {
                return j + 1;
            }
            j++;
        }
        return n;
    }

    private static int skipLineComment(String sql, int i, int n) {
        int j = i;
        while (j < n && sql.charAt(j) != '\n') {
            j++;
        }
        return j;
    }

    private static int skipBlockComment(String sql, int i, int n) {
        int j = i + 2;
        while (j + 1 < n) {
            if (sql.charAt(j) == '*' && sql.charAt(j + 1) == '/') {
                return j + 2;
            }
            j++;
        }
        return n;
    }

    private static int dollarTagEnd(String sql, int i, int n) {
        int j = i + 1;
        while (j < n && (Character.isLetterOrDigit(sql.charAt(j)) || sql.charAt(j) == '_')) {
            j++;
        }
        if (j < n && sql.charAt(j) == '$') {
            return j + 1;
        }
        return -1;
    }

    private static int skipDollarQuoted(String sql, int contentStart, int n) {
        int i = contentStart;
        while (i < n) {
            if (sql.charAt(i) == '$') {
                int tagEnd = dollarTagEnd(sql, i, n);
                if (tagEnd > 0) {
                    return tagEnd;
                }
            }
            i++;
        }
        return n;
    }

    private static final class Token {
        private final String text;
        private final int start;
        private final int depth;

        private Token(String text, int start, int depth) {
            this.text = text;
            this.start = start;
            this.depth = depth;
        }
    }
}
