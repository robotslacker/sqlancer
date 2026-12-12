package sqlancer.dameng;

import java.sql.Connection;

import sqlancer.SQLConnection;

/**
 * A connection that also gives the JDBC connection, for the DML oracle, which runs its statements in a transaction that
 * it rolls back.
 */
public class DamengConnection extends SQLConnection {

    private final Connection connection;

    public DamengConnection(Connection connection) {
        super(connection);
        this.connection = connection;
    }

    public Connection getJdbcConnection() {
        return connection;
    }

}
