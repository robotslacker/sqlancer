package sqlancer.dameng;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import sqlancer.Randomly;
import sqlancer.SQLConnection;
import sqlancer.common.schema.AbstractRelationalTable;
import sqlancer.common.schema.AbstractSchema;
import sqlancer.common.schema.AbstractTableColumn;
import sqlancer.common.schema.AbstractTables;
import sqlancer.common.schema.TableIndex;
import sqlancer.dameng.DamengProvider.DamengGlobalState;

public class DamengSchema extends AbstractSchema<DamengGlobalState, DamengSchema.DamengTable> {

    // the names of the sequences in the schema
    private final List<String> sequences;

    /**
     * The type categories the expression generator works with. DM separates predicates from values: a comparison, IS
     * NULL, LIKE, AND, OR or NOT is a PREDICATE, which can only stand where a condition is expected (WHERE, ON, CASE
     * WHEN, an operand of AND/OR/NOT) and can neither be compared, nor tested with IS NULL, nor selected. A BOOLEAN is
     * a value (a column, TRUE, FALSE, a CASE): it can be stored, compared and selected, and can also stand as a
     * condition.
     */
    public enum DamengDataType {
        INT, DECIMAL, DOUBLE, VARCHAR, BOOLEAN, DATE, TIME, TIMESTAMP, PREDICATE;

        public static DamengDataType getRandomStorable() {
            return Randomly.fromOptions(INT, DECIMAL, DOUBLE, VARCHAR, BOOLEAN, DATE, TIME, TIMESTAMP);
        }

        public boolean isNumeric() {
            return this == INT || this == DECIMAL || this == DOUBLE;
        }

        public boolean isDatetime() {
            return this == DATE || this == TIME || this == TIMESTAMP;
        }
    }

    /** A column type as written in DDL, e.g. {@code NUMBER(10,2)}, {@code VARCHAR(20)} or {@code TIMESTAMP(3)}. */
    public static class DamengCompositeDataType {

        /** For TIME and TIMESTAMP: the fractional second precision was not given. */
        public static final int DEFAULT_PRECISION = -1;

        private final DamengDataType type;
        private final String typeName;
        private final int precision;
        private final int scale;

        public DamengCompositeDataType(DamengDataType type, String typeName, int precision, int scale) {
            this.type = type;
            this.typeName = typeName;
            this.precision = precision;
            this.scale = scale;
        }

        public static DamengCompositeDataType fromType(DamengDataType type) {
            return new DamengCompositeDataType(type, type.name(), DEFAULT_PRECISION, 0);
        }

        public static DamengCompositeDataType getRandomStorable() {
            DamengDataType type = DamengDataType.getRandomStorable();
            switch (type) {
            case INT:
                return new DamengCompositeDataType(type, Randomly.fromOptions("INT", "INTEGER", "BIGINT", "SMALLINT"),
                        0, 0);
            case DECIMAL:
                int precision = (int) Randomly.getNotCachedInteger(1, 39);
                int scale = (int) Randomly.getNotCachedInteger(0, precision + 1);
                return new DamengCompositeDataType(type, Randomly.fromOptions("DECIMAL", "NUMBER", "NUMERIC"),
                        precision, scale);
            case DOUBLE:
                return new DamengCompositeDataType(type, Randomly.fromOptions("DOUBLE", "REAL", "FLOAT"), 0, 0);
            case VARCHAR:
                return new DamengCompositeDataType(type, Randomly.fromOptions("VARCHAR", "VARCHAR2", "CHAR"),
                        (int) Randomly.getNotCachedInteger(1, 50), 0);
            case BOOLEAN:
                return new DamengCompositeDataType(type, Randomly.fromOptions("BOOLEAN", "BOOL"), 0, 0);
            case DATE:
                return new DamengCompositeDataType(type, "DATE", 0, 0);
            case TIME:
                return new DamengCompositeDataType(type, "TIME", randomFractionalPrecision(), 0);
            case TIMESTAMP:
                return new DamengCompositeDataType(type, Randomly.fromOptions("TIMESTAMP", "DATETIME"),
                        randomFractionalPrecision(), 0);
            default:
                throw new AssertionError(type);
            }
        }

        private static int randomFractionalPrecision() {
            return Randomly.getBoolean() ? DEFAULT_PRECISION : (int) Randomly.getNotCachedInteger(0, 7);
        }

        public DamengDataType getType() {
            return type;
        }

        public int getPrecision() {
            return precision;
        }

        public int getScale() {
            return scale;
        }

        // the DDL spelling of the type
        public String toDDL() {
            switch (type) {
            case DECIMAL:
                return String.format("%s(%d,%d)", typeName, precision, scale);
            case VARCHAR:
                return String.format("%s(%d)", typeName, precision);
            case TIME:
            case TIMESTAMP:
                return precision == DEFAULT_PRECISION ? typeName : String.format("%s(%d)", typeName, precision);
            default:
                return typeName;
            }
        }

        @Override
        public String toString() {
            return toDDL();
        }

    }

    public static class DamengColumn extends AbstractTableColumn<DamengTable, DamengCompositeDataType> {

        public DamengColumn(String name, DamengTable table, DamengCompositeDataType type) {
            super(name, table, type);
        }

    }

    public static class DamengTables extends AbstractTables<DamengTable, DamengColumn> {

        public DamengTables(List<DamengTable> tables) {
            super(tables);
        }

    }

    public static class DamengTable extends AbstractRelationalTable<DamengColumn, TableIndex, DamengGlobalState> {

        // how the table is named in a FROM clause: its name, or "name alias" for an aliased copy (see
        // DamengExpressionGenerator)
        private String fromItem;

        public DamengTable(String tableName, List<DamengColumn> columns, List<TableIndex> indexes, boolean isView) {
            super(tableName, columns, indexes, isView);
        }

        public String getFromItem() {
            return fromItem == null ? getName() : fromItem;
        }

        public void setFromItem(String fromItem) {
            this.fromItem = fromItem;
        }

    }

    public DamengSchema(List<DamengTable> databaseTables, List<String> sequences) {
        super(databaseTables);
        this.sequences = sequences;
    }

    public List<String> getSequences() {
        return sequences;
    }

    public String getFreeSequenceName() {
        for (int i = 0;; i++) {
            String name = "SEQ" + i;
            if (!sequences.contains(name)) {
                return name;
            }
        }
    }

    public DamengTables getRandomTableNonEmptyTables() {
        return new DamengTables(Randomly.nonEmptySubset(getDatabaseTables()));
    }

    /**
     * Reads the tables of the schema named after the database from DM's Oracle-compatible dictionary views, with one
     * query for the columns, one for the views, one for the indexes and one for the sequences, to keep round trips few
     * on a slow link.
     *
     * TODO(dameng): check that ALL_TAB_COLUMNS.OWNER holds the schema name (and not the schema's owning user) on the
     * target version.
     *
     * @param con
     *            the connection
     * @param databaseName
     *            the database name, which is also the name of the DM schema
     *
     * @return the tables, views and their columns in the schema
     *
     * @throws SQLException
     *             if a dictionary view cannot be read
     */
    public static DamengSchema fromConnection(SQLConnection con, String databaseName) throws SQLException {
        String owner = databaseName.toUpperCase();
        Map<String, List<DamengColumn>> columnsByTable = new LinkedHashMap<>();
        try (Statement s = con.createStatement()) {
            try (ResultSet rs = s.executeQuery(String.format(
                    "SELECT TABLE_NAME, COLUMN_NAME, DATA_TYPE, DATA_LENGTH, DATA_PRECISION, DATA_SCALE FROM ALL_TAB_COLUMNS"
                            + " WHERE OWNER = '%s' ORDER BY TABLE_NAME, COLUMN_ID",
                    owner))) {
                while (rs.next()) {
                    String tableName = rs.getString(1);
                    String columnName = rs.getString(2);
                    DamengCompositeDataType type = toType(rs.getString(3), rs.getInt(4), rs.getInt(5), rs.getInt(6));
                    if (type == null) {
                        // a view column of a type the generator does not know (e.g. CLOB); it is left out
                        continue;
                    }
                    columnsByTable.computeIfAbsent(tableName, k -> new ArrayList<>())
                            .add(new DamengColumn(columnName, null, type));
                }
            }
        }
        Set<String> views = new HashSet<>();
        try (Statement s = con.createStatement()) {
            try (ResultSet rs = s
                    .executeQuery(String.format("SELECT VIEW_NAME FROM ALL_VIEWS WHERE OWNER = '%s'", owner))) {
                while (rs.next()) {
                    views.add(rs.getString(1));
                }
            }
        }
        Map<String, List<TableIndex>> indexesByTable = new LinkedHashMap<>();
        try (Statement s = con.createStatement()) {
            try (ResultSet rs = s.executeQuery(
                    String.format("SELECT TABLE_NAME, INDEX_NAME FROM ALL_INDEXES WHERE TABLE_OWNER = '%s'", owner))) {
                while (rs.next()) {
                    indexesByTable.computeIfAbsent(rs.getString(1), k -> new ArrayList<>())
                            .add(TableIndex.create(rs.getString(2)));
                }
            }
        }
        List<String> sequences = new ArrayList<>();
        try (Statement s = con.createStatement()) {
            try (ResultSet rs = s.executeQuery(
                    String.format("SELECT SEQUENCE_NAME FROM ALL_SEQUENCES WHERE SEQUENCE_OWNER = '%s'", owner))) {
                while (rs.next()) {
                    sequences.add(rs.getString(1));
                }
            }
        }
        List<DamengTable> tables = new ArrayList<>();
        for (Map.Entry<String, List<DamengColumn>> e : columnsByTable.entrySet()) {
            List<TableIndex> indexes = indexesByTable.getOrDefault(e.getKey(), new ArrayList<>());
            DamengTable t = new DamengTable(e.getKey(), e.getValue(), indexes, views.contains(e.getKey()));
            for (DamengColumn c : e.getValue()) {
                c.setTable(t);
            }
            tables.add(t);
        }
        return new DamengSchema(tables, sequences);
    }

    static DamengCompositeDataType toType(String dataType, int length, int precision, int scale) {
        String t = dataType.toUpperCase();
        switch (t) {
        case "INT":
        case "INTEGER":
        case "BIGINT":
        case "SMALLINT":
        case "TINYINT":
        case "BYTE":
            return new DamengCompositeDataType(DamengDataType.INT, t, 0, 0);
        case "DEC":
        case "DECIMAL":
        case "NUMBER":
        case "NUMERIC":
            return new DamengCompositeDataType(DamengDataType.DECIMAL, t, precision, scale);
        case "DOUBLE":
        case "DOUBLE PRECISION":
        case "FLOAT":
        case "REAL":
            return new DamengCompositeDataType(DamengDataType.DOUBLE, t, 0, 0);
        case "CHAR":
        case "CHARACTER":
        case "VARCHAR":
        case "VARCHAR2":
            return new DamengCompositeDataType(DamengDataType.VARCHAR, t, length, 0);
        case "BOOLEAN":
        case "BOOL":
            return new DamengCompositeDataType(DamengDataType.BOOLEAN, t, 0, 0);
        case "DATE":
            return new DamengCompositeDataType(DamengDataType.DATE, t, 0, 0);
        case "TIME":
            // DATA_SCALE holds the fractional second precision
            return new DamengCompositeDataType(DamengDataType.TIME, t, scale, 0);
        case "TIMESTAMP":
        case "DATETIME":
            return new DamengCompositeDataType(DamengDataType.TIMESTAMP, t, scale, 0);
        default:
            return null;
        }
    }

}
