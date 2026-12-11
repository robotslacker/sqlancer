package sqlancer.dameng;

/**
 * Known DM bugs that the generators avoid while they are open, so that a run does not keep finding them. Each flag is
 * named after its issue in https://github.com/robotslacker/sqlancer/issues; set it to false once the bug is fixed.
 */
public final class DamengBugs {

    // https://github.com/robotslacker/sqlancer/issues/2: FULL OUTER JOIN with an OR (or NOT BETWEEN) in ON that refers
    // to the left table, filtered in WHERE on a left-table column, returns an extra NULL-padded row
    public static boolean bug2 = true;

    private DamengBugs() {
    }

}
