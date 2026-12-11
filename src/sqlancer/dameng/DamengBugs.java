package sqlancer.dameng;

/**
 * Known DM bugs that the generators avoid while they are open, so that a run does not keep finding them. Each flag is
 * named after its issue in https://github.com/robotslacker/sqlancer/issues; set it to false once the bug is fixed.
 *
 * <p>
 * Open bugs without a workaround (rare enough not to need one): #1 (year 0 from date arithmetic), #6 (NOT NOT on a
 * constant CASE that is NULL, in a multi-table query), #10 (CASE ... LIKE on all-blank CHAR values depends on the row
 * order), #13 ([-2612] Internal error for HAVING ('a' || MAX('b')) IS NOT NULL on a grouped view).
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

    // https://github.com/robotslacker/sqlancer/issues/7: with an index on a VARCHAR column, GROUP BY and UNION split
    // equal strings into several groups when they alternate with strings that compare equal to them but for trailing
    // spaces ('' and ' '); string constants get no trailing spaces, so that such pairs are rare
    public static boolean bug7 = true;

    // https://github.com/robotslacker/sqlancer/issues/8: a UNION [ALL] of queries on a view, with a scalar subquery on
    // the view that aggregates columns of the enclosing query, crashes the server (signal 11); views are made
    // without DISTINCT, and scalar subqueries aggregate their own columns only
    public static boolean bug8 = true;

    // https://github.com/robotslacker/sqlancer/issues/9: MIN/MAX read from an index under a filter like
    // "c <> x OR c IS NULL" return NULL; TLP_AGGREGATE checks SUM and COUNT only
    public static boolean bug9 = true;

    // https://github.com/robotslacker/sqlancer/issues/11 and https://github.com/robotslacker/sqlancer/issues/12:
    // subqueries
    // over the NULLs an outer join pads in give wrong results (NOT ((x > ANY (empty)) AND TRUE), (SELECT COUNT(*) ...
    // WHERE c = x) IS NOT NULL); queries with an outer join get no subqueries
    public static boolean bug11 = true;

    private DamengBugs() {
    }

}
