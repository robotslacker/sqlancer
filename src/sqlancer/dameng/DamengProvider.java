package sqlancer.dameng;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

import com.google.auto.service.AutoService;

import sqlancer.AbstractAction;
import sqlancer.DatabaseProvider;
import sqlancer.IgnoreMeException;
import sqlancer.MainOptions;
import sqlancer.Randomly;
import sqlancer.SQLConnection;
import sqlancer.SQLGlobalState;
import sqlancer.SQLProviderAdapter;
import sqlancer.StatementExecutor;
import sqlancer.common.query.SQLQueryAdapter;
import sqlancer.common.query.SQLQueryProvider;
import sqlancer.dameng.gen.DamengDeleteGenerator;
import sqlancer.dameng.gen.DamengIndexGenerator;
import sqlancer.dameng.gen.DamengInsertGenerator;
import sqlancer.dameng.gen.DamengMergeGenerator;
import sqlancer.dameng.gen.DamengSequenceGenerator;
import sqlancer.dameng.gen.DamengTableGenerator;
import sqlancer.dameng.gen.DamengUpdateGenerator;
import sqlancer.dameng.gen.DamengViewGenerator;

/**
 * Provider for DM (Dameng, 达梦) Database. Each SQLancer database is mapped to a DM schema of the same name, which is
 * dropped and re-created when the database is created.
 */
@AutoService(DatabaseProvider.class)
public class DamengProvider extends SQLProviderAdapter<DamengProvider.DamengGlobalState, DamengOptions> {

    public static final String DEFAULT_HOST = "localhost";
    public static final int DEFAULT_PORT = 5236;
    private static final int SCHEMA_DDL_ATTEMPTS = 10;

    public DamengProvider() {
        super(DamengGlobalState.class, DamengOptions.class);
    }

    public enum Action implements AbstractAction<DamengGlobalState> {
        INSERT(DamengInsertGenerator::getQuery), //
        UPDATE(DamengUpdateGenerator::getQuery), //
        DELETE(DamengDeleteGenerator::getQuery), //
        MERGE(DamengMergeGenerator::getQuery), //
        CREATE_INDEX(DamengIndexGenerator::getQuery), //
        CREATE_VIEW(DamengViewGenerator::getQuery), //
        CREATE_SEQUENCE(DamengSequenceGenerator::create), //
        ALTER_SEQUENCE(DamengSequenceGenerator::alter), //
        COMMIT((g) -> new SQLQueryAdapter("COMMIT"));

        private final SQLQueryProvider<DamengGlobalState> sqlQueryProvider;

        Action(SQLQueryProvider<DamengGlobalState> sqlQueryProvider) {
            this.sqlQueryProvider = sqlQueryProvider;
        }

        @Override
        public SQLQueryAdapter getQuery(DamengGlobalState state) throws Exception {
            return sqlQueryProvider.getQuery(state);
        }
    }

    private static int mapActions(DamengGlobalState globalState, Action a) {
        Randomly r = globalState.getRandomly();
        switch (a) {
        case INSERT:
            return r.getInteger(0, globalState.getOptions().getMaxNumberInserts());
        case UPDATE:
        case DELETE:
        case MERGE:
            return r.getInteger(0, 5);
        case CREATE_INDEX:
            return r.getInteger(0, 3);
        case CREATE_VIEW:
        case CREATE_SEQUENCE:
            return r.getInteger(0, 2);
        case ALTER_SEQUENCE:
            return r.getInteger(0, 3);
        case COMMIT:
            return r.getInteger(0, 2);
        default:
            throw new AssertionError(a);
        }
    }

    public static class DamengGlobalState extends SQLGlobalState<DamengOptions, DamengSchema> {

        @Override
        protected DamengSchema readSchema() throws SQLException {
            return DamengSchema.fromConnection(getConnection(), getDatabaseName());
        }

    }

    @Override
    public void generateDatabase(DamengGlobalState globalState) throws Exception {
        for (int i = 0; i < Randomly.fromOptions(1, 2, 3); i++) {
            boolean success;
            int attempts = 0;
            do {
                SQLQueryAdapter qt = DamengTableGenerator.getQuery(globalState);
                success = globalState.executeStatement(qt);
            } while (!success && ++attempts < 20);
        }
        if (globalState.getSchema().getDatabaseTables().isEmpty()) {
            throw new IgnoreMeException();
        }
        StatementExecutor<DamengGlobalState, Action> se = new StatementExecutor<>(globalState, Action.values(),
                DamengProvider::mapActions, (q) -> {
                    if (globalState.getSchema().getDatabaseTables().isEmpty()) {
                        throw new IgnoreMeException();
                    }
                });
        se.executeStatements();
    }

    @Override
    public SQLConnection createDatabase(DamengGlobalState globalState) throws SQLException {
        MainOptions options = globalState.getOptions();
        DamengOptions dmOptions = globalState.getDbmsSpecificOptions();
        String url = dmOptions.getConnectionURL();
        if (url == null) {
            String host = options.getHost() == null ? DEFAULT_HOST : options.getHost();
            int port = options.getPort() == MainOptions.NO_SET_PORT ? DEFAULT_PORT : options.getPort();
            url = String.format("jdbc:dm://%s:%d", host, port);
        }
        String schemaName = globalState.getDatabaseName().toUpperCase();
        globalState.getState().logStatement("-- DM schema " + schemaName);
        loadDriver();
        Connection con = DriverManager.getConnection(url, options.getUserName(), options.getPassword());
        try {
            recreateSchema(con, schemaName);
        } catch (SQLException | RuntimeException e) {
            con.close();
            throw e;
        }
        globalState.getState().logStatement("CREATE SCHEMA " + schemaName);
        globalState.getState().logStatement("SET SCHEMA " + schemaName);
        return new DamengConnection(con);
    }

    // Drops and re-creates the schema of a database. Threads that do this at the same time can deadlock in DM's data
    // dictionary ("Deadlock" from CREATE SCHEMA or DROP SCHEMA; DM detects it and aborts one of them), so a deadlock is
    // retried after a random pause, and after the last attempt the database is skipped rather than reported.
    private static void recreateSchema(Connection con, String schemaName) throws SQLException {
        for (int attempt = 1;; attempt++) {
            try (Statement s = con.createStatement()) {
                try {
                    s.execute("DROP SCHEMA " + schemaName + " CASCADE");
                } catch (SQLException e) {
                    if (isDeadlock(e)) {
                        throw e;
                    }
                    // otherwise the schema does not exist yet
                }
                s.execute("CREATE SCHEMA " + schemaName);
                s.execute("SET SCHEMA " + schemaName);
                return;
            } catch (SQLException e) {
                if (!isDeadlock(e)) {
                    throw e;
                }
                if (attempt == SCHEMA_DDL_ATTEMPTS) {
                    throw new IgnoreMeException();
                }
                try {
                    Thread.sleep(Randomly.getNotCachedInteger(50, 500 * attempt));
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new IgnoreMeException();
                }
            }
        }
    }

    private static boolean isDeadlock(SQLException e) {
        return e.getMessage() != null && e.getMessage().contains("Deadlock");
    }

    /**
     * The DM JDBC driver is not a Maven dependency: the jar that matches the server is put on the classpath at run time
     * (see scripts/dameng). Older driver jars do not register themselves through java.sql.Driver services, so the
     * driver class is loaded explicitly.
     */
    private static void loadDriver() throws SQLException {
        try {
            Class.forName("dm.jdbc.driver.DmDriver");
        } catch (ClassNotFoundException e) {
            throw new SQLException("DM JDBC driver (dm.jdbc.driver.DmDriver) is not on the classpath", e);
        }
    }

    @Override
    public String getDBMSName() {
        return "dameng";
    }

}
