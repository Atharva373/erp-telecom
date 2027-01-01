package com.atharva.erp_telecom.database;

import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.util.List;

/** Everything PostgreSQL knows about the tables, one line each, so that two databases can be compared. */
final class DatabaseStructure {

    /** In both queries %s is the name of a constraint, or nothing. */
    private static final String LINES = """
            SELECT 'column ' || c.relname || '.' || a.attname || ' ' || format_type(a.atttypid, a.atttypmod)
                   || CASE WHEN a.attnotnull THEN ' not null' ELSE '' END
                   || CASE WHEN a.attidentity <> '' THEN ' identity' ELSE '' END
                   || COALESCE(' default ' || pg_get_expr(d.adbin, d.adrelid), '')
            FROM pg_attribute a
            JOIN pg_class c ON c.oid = a.attrelid
            LEFT JOIN pg_attrdef d ON d.adrelid = a.attrelid AND d.adnum = a.attnum
            WHERE c.relnamespace = 'public'::regnamespace AND c.relkind = 'r' AND a.attnum > 0 AND NOT a.attisdropped
              AND c.relname <> 'flyway_schema_history'
            UNION ALL
            SELECT 'constraint on ' || c.relname || ': ' || %s || pg_get_constraintdef(o.oid)
            FROM pg_constraint o
            JOIN pg_class c ON c.oid = o.conrelid
            WHERE c.relnamespace = 'public'::regnamespace AND c.relname <> 'flyway_schema_history'
            UNION ALL
            SELECT 'index: ' || pg_get_indexdef(i.indexrelid)
            FROM pg_index i
            JOIN pg_class c ON c.oid = i.indrelid
            WHERE c.relnamespace = 'public'::regnamespace AND c.relname <> 'flyway_schema_history'
              AND NOT EXISTS (SELECT 1 FROM pg_constraint o WHERE o.conindid = i.indexrelid AND o.contype IN ('p', 'u'))
            UNION ALL
            SELECT 'sequence ' || sequencename || ' increment ' || increment_by
            FROM pg_sequences WHERE schemaname = 'public'
            ORDER BY 1""";

    private DatabaseStructure() {
    }

    /** With the names of the constraints: for two databases that a later file has to change in the same way. */
    static List<String> withNames(DataSource database) {
        return new JdbcTemplate(database).queryForList(LINES.formatted("o.conname || ' '"), String.class);
    }

    /** Without them, because Hibernate makes up names for what the code does not name. */
    static List<String> withoutNames(DataSource database) {
        return new JdbcTemplate(database).queryForList(LINES.formatted("''"), String.class);
    }
}
