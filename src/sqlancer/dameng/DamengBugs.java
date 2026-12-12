package sqlancer.dameng;

/**
 * Known DM bugs that the generators avoid while they are open, so that a run does not keep finding them. Each flag is
 * named after its issue in https://github.com/robotslacker/sqlancer/issues; set it to false once the bug is fixed.
 *
 * <p>
 * Open bugs without a workaround (rare enough not to need one): #1 (year 0 from date arithmetic), #17 (an error in
 * UNION ALL branches is swallowed and the outer SUM is NULL), #19 (MERGE fails with "Data overflow" on the largest
 * DOUBLE literal, an expected error).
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

    // https://github.com/robotslacker/sqlancer/issues/6: in a multi-table query, NOT (x != x) is true for a column-free
    // x
    // that is NULL; comparisons get an operand that refers to a column, and so do view columns
    public static boolean bug6 = true;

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

    // https://github.com/robotslacker/sqlancer/issues/10: CASE ... LIKE on all-blank CHAR values depends on the row
    // order; string constants are never empty (inserted into a CHAR column, '' becomes all blanks)
    public static boolean bug10 = true;

    // https://github.com/robotslacker/sqlancer/issues/11 and https://github.com/robotslacker/sqlancer/issues/12:
    // subqueries
    // over the NULLs an outer join pads in give wrong results (NOT ((x > ANY (empty)) AND TRUE), (SELECT COUNT(*) ...
    // WHERE c = x) IS NOT NULL); queries with an outer join get no subqueries
    public static boolean bug11 = true;

    // https://github.com/robotslacker/sqlancer/issues/13: HAVING ('a' || MAX('b')) IS NOT NULL on a grouped view fails
    // with [-2612] Internal error; aggregate arguments refer to a column where possible, and TLP_HAVING
    // skips queries on views
    public static boolean bug13 = true;

    // https://github.com/robotslacker/sqlancer/issues/14: on an aggregate view whose WHERE is constant false, an outer
    // constant-false WHERE is ignored (COUNT(*) is 1); view WHERE clauses refer to a column
    public static boolean bug14 = true;

    // https://github.com/robotslacker/sqlancer/issues/15: with an index, a correlated MIN/MAX(...) WHERE outer.c <
    // inner.c returns a value when outer.c is NULL; correlated scalar subqueries use COUNT or SUM only
    public static boolean bug15 = true;

    // https://github.com/robotslacker/sqlancer/issues/16: UNION ALL of outer joins with a view over a cross join gives
    // wrong rows (TLP partitions), with ON ... LIKE ... or with an ON clause that matches no row; joins with a view
    // (or a common table expression) are not outer joins
    public static boolean bug16 = true;

    // https://github.com/robotslacker/sqlancer/issues/18: in MERGE INTO t USING (a source over t) s ON (... s.c ...),
    // DM takes s.c for t.c and refuses to update t.c ([-4064] Columns referenced in the ON Clause cannot be updated);
    // the ON condition of a MERGE whose source is over the target (or over a view) refers to no source column named
    // like
    // a set column
    public static boolean bug18 = true;

    // https://github.com/robotslacker/sqlancer/issues/20: in a MERGE with an UPDATE clause, subqueries in the INSERT
    // clause (VALUES or WHERE) see the rows that the UPDATE clause changed; such INSERT clauses get no subqueries
    public static boolean bug20 = true;

    // https://github.com/robotslacker/sqlancer/issues/21: a CYCLE sequence with a CACHE starts again at its bound after
    // a cached batch wraps around, and repeats values; the sequences of the SEQUENCE oracle are not both CYCLE and
    // cached
    public static boolean bug21 = true;

    // https://github.com/robotslacker/sqlancer/issues/22: ALTER SEQUENCE ... INCREMENT BY before the first NEXTVAL that
    // moves the start value out of the bounds does not widen them, as the manual says it does: past the bound the
    // sequence runs towards, NEXTVAL overflows; past the other one, NEXTVAL returns the value once, and a CYCLE
    // sequence
    // later starts again at the old bound; the SEQUENCE oracle does not make such changes
    public static boolean bug22 = true;

    // https://github.com/robotslacker/sqlancer/issues/23: NVL(MIN(CAST(NULL AS VARCHAR(10))), 'a') as the pattern of a
    // LIKE fails with "Invalid number"; the NULL string constant is NULLIF('a', 'a')
    public static boolean bug23 = true;

    private DamengBugs() {
    }

}
