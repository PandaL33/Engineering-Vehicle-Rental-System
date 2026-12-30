package hk.evr.infra.schema;

import java.util.List;

/** 结构目录（information_schema/pg_catalog 的只读门面），便于在单测里用替身模拟"库里有/没有该列"。 */
public interface SchemaCatalog {

    boolean tableExists(String table);

    boolean columnExists(String table, String column);

    boolean indexExists(String index);

    boolean constraintExists(String constraint);

    boolean isPartitionedTable(String table);

    List<String> primaryKeyColumns(String table);
}
