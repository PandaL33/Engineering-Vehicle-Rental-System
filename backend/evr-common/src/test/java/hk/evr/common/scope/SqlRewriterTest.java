package hk.evr.common.scope;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 谓词注入：位置、占位符下标、字面量与注释不被误判。 */
class SqlRewriterTest {

    @Test
    void appendsToExistingWhere() {
        SqlRewriter.Rewrite rw = SqlRewriter.appendPredicate(
                "UPDATE app_user SET name = ? WHERE id = ? AND version = ?", "app_user.dept_id = ?");
        assertThat(rw.sql()).isEqualTo("UPDATE app_user SET name = ? WHERE id = ? AND version = ?"
                + " AND (app_user.dept_id = ?) ");
        assertThat(rw.parameterIndex()).isEqualTo(3);
    }

    @Test
    void insertsBeforeOrderByAndLimit() {
        SqlRewriter.Rewrite rw = SqlRewriter.appendPredicate(
                "SELECT u.* FROM app_user u WHERE u.name = ? ORDER BY u.created_at LIMIT ? OFFSET ?",
                "u.dept_id = ?");
        assertThat(rw.sql()).isEqualTo("SELECT u.* FROM app_user u WHERE u.name = ?"
                + " AND (u.dept_id = ?) ORDER BY u.created_at LIMIT ? OFFSET ?");
        // 前 1 个 ? 在插入点之前（name），因此新参数下标是 1
        assertThat(rw.parameterIndex()).isEqualTo(1);
    }

    @Test
    void addsWhereWhenAbsent() {
        SqlRewriter.Rewrite rw = SqlRewriter.appendPredicate(
                "SELECT * FROM app_user ORDER BY created_at", "app_user.id = ?");
        assertThat(rw.sql()).isEqualTo("SELECT * FROM app_user WHERE (app_user.id = ?) ORDER BY created_at");
        assertThat(rw.parameterIndex()).isZero();
    }

    @Test
    void ignoresKeywordsInsideStringsAndComments() {
        SqlRewriter.Rewrite rw = SqlRewriter.appendPredicate(
                "UPDATE app_user SET note = 'WHERE order by limit' /* where */ WHERE id = ?", "app_user.dept_id = ?");
        assertThat(rw.sql()).contains("WHERE id = ? AND (app_user.dept_id = ?) ");
        assertThat(rw.parameterIndex()).isEqualTo(1);
    }

    @Test
    void ignoresSubqueryWhere() {
        SqlRewriter.Rewrite rw = SqlRewriter.appendPredicate(
                "UPDATE worksheet SET hours = ? WHERE id IN (SELECT id FROM x WHERE flag = ?)", "worksheet.dept_id = ?");
        assertThat(rw.sql()).endsWith("WHERE id IN (SELECT id FROM x WHERE flag = ?) AND (worksheet.dept_id = ?) ");
        assertThat(rw.parameterIndex()).isEqualTo(2);
    }

    @Test
    void stripsTrailingSemicolon() {
        SqlRewriter.Rewrite rw = SqlRewriter.appendPredicate("DELETE FROM app_user WHERE id = ?;", "app_user.dept_id = ?");
        assertThat(rw.sql()).doesNotContain(";");
    }
}
