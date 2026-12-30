package hk.evr.infra.schema;

import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.util.List;

/** 基于 PostgreSQL information_schema / pg_catalog 的结构目录实现。 */
public class JdbcSchemaCatalog implements SchemaCatalog {

    private final JdbcTemplate jdbc;
    private final String schema;

    public JdbcSchemaCatalog(DataSource dataSource, String schema) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.schema = schema;
    }

    @Override
    public boolean tableExists(String table) {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.tables WHERE table_schema = ? AND table_name = ?",
                Integer.class, schema, table);
        return count != null && count > 0;
    }

    @Override
    public boolean columnExists(String table, String column) {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.columns WHERE table_schema = ? AND table_name = ?"
                        + " AND column_name = ?",
                Integer.class, schema, table, column);
        return count != null && count > 0;
    }

    @Override
    public boolean indexExists(String index) {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM pg_indexes WHERE schemaname = ? AND indexname = ?",
                Integer.class, schema, index);
        return count != null && count > 0;
    }

    @Override
    public boolean constraintExists(String constraint) {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM pg_constraint c JOIN pg_namespace n ON n.oid = c.connamespace"
                        + " WHERE n.nspname = ? AND c.conname = ?",
                Integer.class, schema, constraint);
        return count != null && count > 0;
    }

    @Override
    public boolean isPartitionedTable(String table) {
        List<String> relkinds = jdbc.queryForList(
                "SELECT c.relkind::text FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace"
                        + " WHERE n.nspname = ? AND c.relname = ?",
                String.class, schema, table);
        return !relkinds.isEmpty() && "p".equals(relkinds.get(0));
    }

    @Override
    public List<String> primaryKeyColumns(String table) {
        return jdbc.queryForList(
                "SELECT a.attname FROM pg_index i"
                        + " JOIN pg_attribute a ON a.attrelid = i.indrelid AND a.attnum = ANY (i.indkey)"
                        + " JOIN pg_class c ON c.oid = i.indrelid"
                        + " JOIN pg_namespace n ON n.oid = c.relnamespace"
                        + " WHERE n.nspname = ? AND c.relname = ? AND i.indisprimary",
                String.class, schema, table);
    }
}
