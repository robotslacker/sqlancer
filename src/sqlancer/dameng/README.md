# SQLancer for DM (Dameng / 达梦)

Status: **skeleton, not yet run against a real server.** It compiles and passes checkstyle/PMD/format checks, but
every DM-specific assumption below needs to be verified on the target server and against the SQL manual.

## Running

The DM JDBC driver is not a Maven dependency: put the jar that matches the server on the classpath.

```bash
java -cp target/sqlancer-2.0.0.jar:/path/to/DmJdbcDriver.jar sqlancer.Main \
    --host HOST --port 5236 --username USER --password PASS --num-threads 4 dameng --oracle NOREC
```

On a slow link, run on the remote side with [scripts/dameng](../../../scripts/dameng/README.md).

Options of `dameng`: `--oracle TLP_WHERE|NOREC` (several allowed), `--connection-url=jdbc:dm://...` (overrides
`--host`/`--port`, e.g. to add `socketTimeout`).

## Design

- **Isolation**: each SQLancer database (`database0`, `database1`, ... one per thread) is a DM *schema*.
  `createDatabase` runs `DROP SCHEMA <db> CASCADE`, `CREATE SCHEMA <db>`, `SET SCHEMA <db>`. The user needs the
  privilege to create schemas.
- **Schema reading**: one query each on `ALL_TAB_COLUMNS`, `ALL_VIEWS` and `ALL_INDEXES` filtered by `OWNER` = schema
  name (few round trips).
- **Types**: generator categories INT (INT/INTEGER/BIGINT/SMALLINT), DECIMAL (DECIMAL/NUMBER/NUMERIC(p,s)), DOUBLE
  (DOUBLE/REAL/FLOAT), VARCHAR (VARCHAR/VARCHAR2/CHAR(n)). BOOLEAN exists only as the type of predicates, as in
  Oracle.
- **Expressions** (typed, every operand gets the type its operator expects): AND/OR/NOT, comparisons, IS [NOT] NULL,
  [NOT] BETWEEN, [NOT] IN, [NOT] LIKE, `+ - * /` (no `/` on INT), unary `+ -`, `||`, searched CASE, ABS, MOD, CEIL,
  FLOOR, ROUND, TRUNC, SIGN, UPPER, LOWER, TRIM, LTRIM, RTRIM.
- **Statements**: CREATE TABLE (NOT NULL, UNIQUE, table-level PRIMARY KEY/UNIQUE), INSERT (single and multi-row
  VALUES), UPDATE, DELETE, CREATE [UNIQUE] INDEX, COMMIT.
- **Queries**: joins INNER/LEFT/RIGHT/FULL OUTER/CROSS; Oracle-style `OFFSET n ROWS FETCH FIRST n ROWS ONLY` in the
  visitor (no generator uses it yet).
- **Oracles**: TLP_WHERE, NOREC (the generic ones from `sqlancer.common.oracle`).

## To verify on a real server (TODO)

1. `ALL_TAB_COLUMNS.OWNER` / `ALL_INDEXES.TABLE_OWNER` hold the schema name, not the owning user.
2. `DROP SCHEMA ... CASCADE`, `SET SCHEMA` and the privileges they need.
3. Error messages: `DamengErrors` lists first guesses in Chinese and English; replace them with what the server really
   says (language setting, error codes).
4. Literals: `1.5E0` is read as DOUBLE and `1.5` as DECIMAL; large integer literals; `''` vs NULL (depends on
   `COMPATIBLE_MODE`; record the mode in the report).
5. Multi-row `INSERT ... VALUES (...), (...)`.
6. Integer overflow and `INT / INT` semantics; `MOD`, `ROUND`, `TRUNC` on each type.
7. Identifier case: unquoted names are folded to upper case (T0, C0); check `CASE_SENSITIVE`.

## Next steps (after the server and the manual are available)

- Expected errors from real runs, until a smoke run has no `unexpected-error` entries.
- More types: DATE/TIME/TIMESTAMP, CHAR padding semantics, BINARY/VARBINARY, CLOB in limited places.
- Views, CAST, more functions (string, numeric, date), subqueries (EXISTS, IN (SELECT ...), scalar), GROUP BY.
- Oracles: TLP_DISTINCT/GROUP_BY/HAVING/AGGREGATE, PQS once there is an expression evaluator, CERT/EET.
- DM-specific features: HUGE tables, clustered primary keys (`CLUSTER PRIMARY KEY`), `COMPATIBLE_MODE` variations,
  hints, statistics (`DBMS_STATS`/`SP_` procedures), partitions.
