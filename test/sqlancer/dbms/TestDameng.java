package sqlancer.dbms;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.junit.jupiter.api.Test;

import sqlancer.Main;

public class TestDameng {

    // needs a DM server and the DM JDBC driver on the test classpath; DAMENG_HOST, DAMENG_PORT, DAMENG_USER and
    // DAMENG_PASSWORD default to localhost, 5236, SQLANCER and SQLANCER
    private static String env(String key, String defaultValue) {
        String value = System.getenv(key);
        return value == null ? defaultValue : value;
    }

    private static int run(String oracle) {
        return Main.executeMain(
                new String[] { "--random-seed", "0", "--timeout-seconds", TestConfig.SECONDS, "--num-threads", "2",
                        "--num-queries", TestConfig.NUM_QUERIES, "--host", env("DAMENG_HOST", "localhost"), "--port",
                        env("DAMENG_PORT", "5236"), "--username", env("DAMENG_USER", "SQLANCER"), "--password",
                        env("DAMENG_PASSWORD", "SQLANCER"), "dameng", "--oracle", oracle });
    }

    @Test
    public void testDamengTLPWhere() {
        assumeTrue(TestConfig.isEnvironmentTrue(TestConfig.DAMENG_ENV));
        assertEquals(0, run("TLP_WHERE"));
    }

    @Test
    public void testDamengNoREC() {
        assumeTrue(TestConfig.isEnvironmentTrue(TestConfig.DAMENG_ENV));
        assertEquals(0, run("NOREC"));
    }

}
