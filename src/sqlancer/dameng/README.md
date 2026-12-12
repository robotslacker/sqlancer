# SQLancer for DM (Dameng / 达梦)

Status: eight oracles (TLP_WHERE, NOREC, TLP_GROUP_BY, TLP_HAVING, TLP_DISTINCT, TLP_AGGREGATE, DML, SEQUENCE) run
against DM V9
(9.1.0.55, build 20261203). The DM bugs found so far are listed in [DamengBugs](DamengBugs.java), each with its
issue; the generators avoid them while they are open.

Target server settings: `COMPATIBLE_MODE=0` (so `''` is not NULL), case sensitive (unquoted names are upper-cased),
`UNICODE_FLAG=0` (GB18030), `CALC_AS_DECIMAL=0` (`7/2` = 3 on integers). Error messages are English with a code,
e.g. `[-6103]:Divide zero.`; `DamengErrors` lists the ones seen so far.

## Running

The DM JDBC driver is not a Maven dependency: put the jar that matches the server on the classpath.

```bash
java -cp target/sqlancer-2.0.0.jar:/path/to/DmJdbcDriver.jar sqlancer.Main \
    --host HOST --port 5236 --username USER --password PASS --num-threads 4 dameng --oracle NOREC
```

On a slow link, run on the remote side with [scripts/dameng](../../../scripts/dameng/README.md). For long runs, add
`--log-each-select false` (otherwise every query is written to a log) and `--num-queries N` (a new database every N
queries).

Options of `dameng`: `--oracle NAME` (several allowed; TLP_WHERE, NOREC, TLP_GROUP_BY, TLP_HAVING, TLP_DISTINCT,
TLP_AGGREGATE, DML, SEQUENCE), `--connection-url=jdbc:dm://...` (overrides `--host`/`--port`, e.g. to add `socketTimeout`).

## Design

- **Isolation**: each SQLancer database (`database0`, `database1`, ... one per thread) is a DM *schema*.
  `createDatabase` runs `DROP SCHEMA <db> CASCADE`, `CREATE SCHEMA <db>`, `SET SCHEMA <db>`, retrying on deadlocks in
  the dictionary between threads. The user needs the privilege to create schemas.
- **Schema reading**: one query each on `ALL_TAB_COLUMNS`, `ALL_VIEWS`, `ALL_INDEXES` and `ALL_SEQUENCES` filtered by
  the schema name. View columns are typed by DM (e.g. `SUM` of an INT is a BIGINT); columns of other types are left out.
- **Types**: INT (INT/INTEGER/BIGINT/SMALLINT/TINYINT), DECIMAL (DECIMAL/NUMBER/NUMERIC(p,s)), DOUBLE
  (DOUBLE/REAL/FLOAT), VARCHAR (VARCHAR/VARCHAR2/CHAR(n)), BOOLEAN, DATE, TIME(p), TIMESTAMP/DATETIME(p).
- **Predicates and BOOLEAN values** are kept apart, because DM keeps them apart: a predicate (comparison, IS NULL,
  LIKE, AND/OR/NOT, EXISTS, ...) cannot be compared, tested with IS NULL or selected, while a BOOLEAN value (column,
  TRUE/FALSE, CASE) can, and can also stand as a condition. The generator has a PREDICATE type besides BOOLEAN; TLP's
  NULL partition maps the predicate to a value first: `(CASE WHEN p THEN 1 WHEN NOT p THEN 0 END) IS NULL`.
- **NULL**: typed (`CAST(NULL AS DATE)`) for every type but the numeric ones; a bare NULL is a number in DM
  (`NULL + 1`, `MIN(NULL)`), and a CASE whose results are all bare NULLs is not a condition.
- **Expressions** (typed, every operand gets the type its operator expects): AND/OR/NOT, comparisons, IS [NOT] NULL,
  [NOT] BETWEEN, [NOT] IN, [NOT] LIKE, `+ - * /` (no `/` on INT), unary `+ -`, `||`, searched CASE, and built-in
  functions:
  - any type: COALESCE, NVL, IFNULL, NULLIF, GREATEST, LEAST, NVL2, DECODE (arguments of one type category);
  - integers: ABS, MOD, SIGN, LENGTH, INSTR, LOCATE, ASCII, BITAND, YEAR, MONTH, DAY, QUARTER, DAYOFYEAR, DAYOFWEEK,
    WEEK, HOUR, MINUTE, SECOND, EXTRACT, DATEDIFF;
  - other numbers: CEIL/CEILING, FLOOR, ROUND/TRUNC (with or without digits), POWER, SQRT, EXP, LN, LOG10, LOG,
    MONTHS_BETWEEN;
  - strings: UPPER, LOWER, TRIM, LTRIM, RTRIM, REVERSE, INITCAP, CONCAT, SUBSTR, LPAD, RPAD, REPLACE, TRANSLATE, LEFT,
    RIGHT, REPEAT, INSERT, CHR, TO_CHAR (numbers and datetimes, with or without a format);
  - datetimes: `DATE/TIMESTAMP ± n` (days), ADD_DAYS, ADD_MONTHS, LAST_DAY, NEXT_DAY, TRUNC/ROUND with a format,
    DATEADD.

  Lengths, positions and digits are mostly small constants. Domain errors (`SQRT(-1)`, `CHR(256)`) are expected
  errors. Random dates avoid 1582-10-05..14 (DM is Julian before 1582-10-15).
- **Subqueries** (in WHERE, select lists and other subqueries, nested up to two levels): `[NOT] EXISTS`,
  `x [NOT] IN (SELECT ...)`, `x op ANY|ALL (SELECT ...)`, and scalar subqueries, which always select an aggregate
  (MAX, MIN, SUM, COUNT) since DM rejects a scalar subquery returning several rows. The subquery's table gets the
  alias `S1`, `S2`, ... (one per level); half of the subqueries are correlated (refer to the enclosing query's
  columns).
- **Aggregate mode** of the generator, for HAVING and grouped views: grouping columns can be used as they are, every
  other column only inside MAX/MIN/SUM/COUNT.
- **Statements**: CREATE TABLE (NOT NULL, UNIQUE, table-level PRIMARY KEY/UNIQUE), INSERT (single and multi-row
  VALUES), UPDATE, DELETE, MERGE INTO (source: table, view or derived table, the target itself included; WHEN
  MATCHED THEN UPDATE ... [WHERE] [DELETE WHERE], WHEN NOT MATCHED THEN INSERT ... [WHERE]), CREATE [UNIQUE] INDEX, CREATE
  SEQUENCE and ALTER SEQUENCE (INSERT and UPDATE use `seq.NEXTVAL` now and then), CREATE VIEW (plain: expressions, DISTINCT, WHERE; or grouped:
  GROUP BY, aggregates, HAVING; over tables and other views), COMMIT.
- **Queries**: joins INNER/LEFT/RIGHT/FULL OUTER/CROSS; Oracle-style `OFFSET n ROWS FETCH FIRST n ROWS ONLY` in the
  visitor (no generator uses it yet).
- **Oracles**: TLP_WHERE and NOREC are the generic ones from `sqlancer.common.oracle`; the others are in `oracle/`:
  TLP_GROUP_BY and TLP_DISTINCT (distinct rows = UNION of the partitions), TLP_HAVING (partitions the groups by a
  HAVING predicate), TLP_AGGREGATE (MIN of MINs, MAX of MAXs, SUM of SUMs, SUM of COUNTs over the partitions).
  DML checks a DELETE, UPDATE or MERGE in a transaction that it rolls back: the table afterwards must hold the rows
  that an INSERT ... SELECT over the old rows put into a scratch table (DMLX), and the affected row count must equal
  a COUNT(*) query.
  SEQUENCE checks the values of a sequence with random options (small ranges that cycle, bounds and increments near
  the limits of BIGINT) against a model of the semantics in the DM SQL manual (3.10): NEXTVAL from DUAL, one per row
  of `SELECT seq.NEXTVAL FROM t WHERE p`, of INSERT ... SELECT, multi-row INSERT ... VALUES and UPDATE, CURRVAL, and
  ALTER SEQUENCE (INCREMENT BY, MIN/MAXVALUE, CYCLE, CACHE, CURRENT VALUE, RESTART) in between.

## Next steps

- Set operations (UNION/INTERSECT/MINUS) in queries, ORDER BY with FETCH FIRST, ROWNUM, CONNECT BY.
- More types and functions: CHAR padding semantics, BINARY/VARBINARY, CLOB in limited places, CAST, TO_NUMBER/TO_DATE,
  regular expression functions, IDENTITY columns.
- Oracles: PQS once there is an expression evaluator, CERT/EET.
- DM-specific features: HUGE tables, clustered primary keys (`CLUSTER PRIMARY KEY`), `COMPATIBLE_MODE` variations,
  hints, statistics (`DBMS_STATS`/`SP_` procedures), partitions.
