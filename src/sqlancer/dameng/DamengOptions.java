package sqlancer.dameng;

import java.util.Arrays;
import java.util.List;

import com.beust.jcommander.Parameter;
import com.beust.jcommander.Parameters;

import sqlancer.DBMSSpecificOptions;

@Parameters(separators = "=", commandDescription = "DM (Dameng) Database")
public class DamengOptions implements DBMSSpecificOptions<DamengOracleFactory> {

    @Parameter(names = "--oracle")
    public List<DamengOracleFactory> oracles = Arrays.asList(DamengOracleFactory.TLP_WHERE);

    @Parameter(names = "--connection-url", description = "Full JDBC URL, e.g. jdbc:dm://host:5236?socketTimeout=60000 "
            + "(overrides --host and --port)")
    public String connectionURL; // NOPMD

    @Override
    public List<DamengOracleFactory> getTestOracleFactory() {
        return oracles;
    }

    public String getConnectionURL() {
        return connectionURL;
    }

}
