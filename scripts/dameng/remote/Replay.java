import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Replays a SQLancer bug log through JDBC, as SQLancer ran it (disql mangles some strings, e.g. backslashes and
 * characters outside the client character set). Runs on the remote host as a single-file program:
 *
 * <pre>
 * java -cp DmJdbcDriver.jar Replay.java URL USER PASSWORD SCHEMA LOG [QUERIES_ONLY]
 * </pre>
 *
 * The statements of the log are executed in a fresh SCHEMA (errors are counted, not fatal); then each query the
 * oracle compared is run and its row count printed, with the value if it returns a single value. With QUERIES_ONLY
 * set to "q", only the queries are run, on the schema as it is.
 */
public final class Replay {

    private Replay() {
    }

    public static void main(String[] args) throws Exception {
        String url = args[0];
        String schema = args[3];
        List<String> lines = Files.readAllLines(Paths.get(args[4]), StandardCharsets.UTF_8);
        boolean queriesOnly = args.length > 5 && "q".equals(args[5]);
        List<String> statements = new ArrayList<>();
        Set<String> queries = new LinkedHashSet<>();
        boolean inSetup = false;
        for (String line : lines) {
            if (line.startsWith("-- DM schema")) {
                inSetup = true;
                continue;
            }
            if (line.startsWith("-- On the database")) {
                inSetup = false;
                continue;
            }
            if (line.startsWith("--")) {
                // "-- SELECT ...;", "-- optimized: SELECT ...;", and "--SELECT ...;\n--SELECT ...;\n-- 1" (aggregates)
                for (String part : line.split("\\\\n")) {
                    String q = part.replaceFirst("^-- ?(optimized: |unoptimized: )?", "");
                    if (q.startsWith("SELECT ")) {
                        queries.add(q.replaceAll(";$", ""));
                    }
                }
                continue;
            }
            if (inSetup && !line.isEmpty() && !line.startsWith("CREATE SCHEMA ") && !line.startsWith("SET SCHEMA ")) {
                statements.add(line.replaceAll(" -- [0-9]+ms;$", "").replaceAll(";$", ""));
            }
        }
        Class.forName("dm.jdbc.driver.DmDriver");
        try (Connection con = DriverManager.getConnection(url, args[1], args[2]); Statement s = con.createStatement()) {
            if (!queriesOnly) {
                try {
                    s.execute("DROP SCHEMA " + schema + " CASCADE");
                } catch (SQLException e) {
                    // does not exist
                }
                s.execute("CREATE SCHEMA " + schema);
            }
            s.execute("SET SCHEMA " + schema);
            if (!queriesOnly) {
                int failed = 0;
                for (String st : statements) {
                    try {
                        s.execute(st);
                    } catch (SQLException e) {
                        failed++;
                    }
                }
                System.out.println("statements: " + statements.size() + ", failed (as expected errors): " + failed);
            }
            for (String q : queries) {
                String head = q.length() > 150 ? q.substring(0, 150) + "..." : q;
                try (ResultSet rs = s.executeQuery(q)) {
                    int rows = 0;
                    String value = null;
                    int columns = rs.getMetaData().getColumnCount();
                    while (rs.next()) {
                        rows++;
                        if (rows == 1 && columns == 1) {
                            value = rs.getString(1);
                        }
                    }
                    System.out.println("rows=" + rows + (rows == 1 && columns == 1 ? " value=" + value : "") + "  "
                            + head);
                } catch (SQLException e) {
                    System.out.println("ERROR " + e.getMessage() + "  " + head);
                }
            }
        }
    }

}
