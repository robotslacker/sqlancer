package sqlancer.dameng;

/**
 * Known DM bugs that the generators avoid while they are open, so that a run does not keep finding them. Each flag is
 * named after its issue in https://github.com/robotslacker/sqlancer/issues; set it to false once the bug is fixed.
 */
public final class DamengBugs {

    // https://github.com/robotslacker/sqlancer/issues/2: FULL OUTER JOIN with an OR (or NOT BETWEEN) in ON that refers
    // to the left table, filtered in WHERE on a left-table column, returns an extra NULL-padded row
    public static boolean bug2 = true;

    // https://github.com/robotslacker/sqlancer/issues/4: a correlated subquery in the ON condition of an outer join,
    // referring to a column of a view or derived table on the nullable side, makes a valid query fail with "Member
    // access [...] unresolved" or "Unsupported SQL type"
    public static boolean bug4 = true;

    // https://github.com/robotslacker/sqlancer/issues/5: "x >= ALL (subquery)" and "x NOT IN (subquery)" are true when
    // the subquery selects a column that an outer join of the enclosing query padded with NULL
    public static boolean bug5 = true;

    private DamengBugs() {
    }

}
